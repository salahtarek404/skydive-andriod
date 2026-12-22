#!/usr/bin/env python3
"""Runs the built APK on a connected emulator and fails on any crash, freeze or broken command.

Adapted from qa/smoke.py in Diva (Copyright (c) 2026 Vaardan Chennupati, MIT,
see licenses/Diva-MIT.txt). Changed: new stages for this app and its safety stops.

Usage: python3 qa/smoke.py path/to/app-debug.apk [output_dir]

Every stage runs even if an earlier one failed, so one run shows all problems.
Note: `uiautomator dump` switches other accessibility services off while it runs, so the
service is turned on again before each stage that needs it.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = "app.skydive.android"
ACTIVITY = f"{PKG}/.MainActivity"
SERVICE = f"{PKG}/app.skydive.device.accessibility.SkydiveService"

results = []
out_dir = Path("qa-out")


def adb(*args, timeout=60):
    try:
        done = subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=timeout)
        return (done.stdout + done.stderr).strip()
    except subprocess.TimeoutExpired:
        return "TIMEOUT"


def sh(command, timeout=60):
    return adb("shell", command, timeout=timeout)


def until(check, timeout=15, every=0.4):
    end = time.time() + timeout
    while time.time() < end:
        value = check()
        if value:
            return value
        time.sleep(every)
    return None


def crashes():
    """Crash and freeze reports for Skydive since the logs were last cleared."""
    text = adb("logcat", "-b", "crash", "-d")
    blocks = [b for b in re.split(r"(?=.*FATAL EXCEPTION|.*\*\*\* \*\*\*)", text) if PKG in b]
    freezes = [x for x in adb("logcat", "-d", "-s", "ActivityManager:E").splitlines() if f"ANR in {PKG}" in x]
    return "\n".join(blocks + freezes).strip()


def screenshot(name):
    with open(out_dir / f"{len(results) + 1:02d}-{name}.png", "wb") as file:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=file, timeout=30, check=False)


def stage(name):
    def run(check):
        print(f"\n=== {name}", flush=True)
        adb("logcat", "-b", "all", "-c")
        try:
            problem = check() or ""
        except Exception as error:  # Keep going: later stages are still useful.
            problem = f"test script error: {type(error).__name__}: {error}"
        time.sleep(1.5)  # Crashes on background threads land slightly later.
        problem = "\n".join(filter(None, [problem, crashes()]))
        try:
            screenshot(re.sub(r"\W+", "-", name.lower()).strip("-"))
        except (OSError, subprocess.SubprocessError) as error:
            print("screenshot failed:", error)
        with open(out_dir / "logcat.txt", "a", encoding="utf-8") as file:
            file.write(f"\n\n######## {name}\n" + adb("logcat", "-d", "-v", "time"))
        results.append((name, problem))
        print(f"FAIL\n{problem}" if problem else "ok", flush=True)

    return run


def nodes():
    for _ in range(3):
        sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml", timeout=40)
        text = sh("cat /sdcard/ui.xml")
        start = text.find("<?xml")
        if start >= 0:
            try:
                return [dict(n.attrib) for n in ET.fromstring(text[start:]).iter("node")]
            except ET.ParseError:
                pass
        time.sleep(1)
    return []


def find(text, exact=False):
    for node in nodes():
        shown = node.get("text", "")
        if shown == text if exact else text.lower() in shown.lower():
            return node
    return None


def center(node):
    left, top, right, bottom = map(int, re.findall(r"\d+", node["bounds"]))
    return (left + right) // 2, (top + bottom) // 2


def tap(node):
    x, y = center(node)
    sh(f"input tap {x} {y}")


def swipe(start, end):
    width, height = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
    sh(f"input swipe {width // 2} {int(height * start)} {width // 2} {int(height * end)} 250")
    time.sleep(0.6)


def scroll_to(text, exact=False, tries=9):
    for _ in range(tries):
        node = find(text, exact)
        if node:
            return node
        swipe(0.75, 0.35)
    return None


def launch(fresh=True):
    if fresh:
        sh(f"am force-stop {PKG}")
    reply = sh(f"am start -W -n {ACTIVITY}")
    if not until(lambda: sh(f"pidof {PKG}"), 10):
        return f"app is not running after launch: {reply}"
    time.sleep(2)
    return None if sh(f"pidof {PKG}") else "app closed itself after launch"


def service_bound():
    dump = sh("dumpsys accessibility")
    bound = re.search(r"Bound services:\{(.*?)\}\s*$", dump, re.S | re.M)
    return bool(bound) and "Skydive" in bound.group(1)


def turn_on_service():
    """Force-stopping the app turns its service off, so this follows every fresh launch."""
    sh("settings delete secure enabled_accessibility_services")
    sh(f"settings put secure enabled_accessibility_services {SERVICE}")
    sh("settings put secure accessibility_enabled 1")
    return until(service_bound, 20)


def front():
    match = re.search(r"ResumedActivity.*? ([\w.]+)/", sh("dumpsys activity activities"))
    return match.group(1) if match else ""


def run_command(line):
    """Types one command into the app, runs it and returns the line shown in the log."""
    problem = launch()
    if problem:
        raise RuntimeError(problem)
    box = scroll_to("Commands", exact=True)
    if not box:
        raise RuntimeError("command box not found")
    tap(box)
    time.sleep(1)
    sh("input text '" + line.replace(" ", "%s") + "'")
    sh("input keyevent KEYCODE_BACK")  # Close the keyboard.
    button = scroll_to("Run commands", exact=True)
    if not button:
        raise RuntimeError("Run commands button not found")
    if not turn_on_service():
        raise RuntimeError("the accessibility service did not start")
    time.sleep(1.5)
    tap(button)
    time.sleep(8)
    if not until(lambda: front() == PKG, 40, every=1):
        raise RuntimeError(f"Skydive did not come back to the front, {front()} is there")
    log = scroll_to(line + ":") or scroll_to("✓ " + line)
    return log["text"] if log else ""


def check_install(apk):
    reply = adb("install", "-r", apk, timeout=180)
    return None if "Success" in reply else reply


def check_sections():
    problem = launch()
    if problem:
        return problem
    names = ("Set up", "Test taps and typing", "Try commands", "About")
    missing = [name for name in names if not scroll_to(name, exact=True)]
    return f"sections not found: {missing}" if missing else None


def check_licences():
    button = scroll_to("Show licences", exact=True)
    if not button:
        return "licence button not found"
    tap(button)
    time.sleep(1)
    return None if find("Raynan Wuyep") or scroll_to("Apache License") else "licence text not shown"


def check_rotation():
    launch()
    sh("settings put system accelerometer_rotation 0")
    for rotation in (1, 0):
        sh(f"settings put system user_rotation {rotation}")
        time.sleep(1.5)
    sh("input keyevent KEYCODE_HOME")
    time.sleep(1)
    return launch(fresh=False)


def check_service():
    launch()
    return None if turn_on_service() else "the accessibility service did not start"


def expect(line, wanted):
    def check():
        shown = run_command(line)
        return None if wanted in shown else f"expected “{wanted}”, got “{shown}”"

    return check


def check_random_taps():
    sh("settings delete secure enabled_accessibility_services")
    launch()
    reply = sh(f"monkey -p {PKG} -s 42 --throttle 40 --pct-syskeys 0 --pct-appswitch 5 400", timeout=180)
    return reply[-3000:] if "CRASH" in reply or "NOT RESPONDING" in reply else None


def main():
    global out_dir
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    if len(sys.argv) > 2:
        out_dir = Path(sys.argv[2])
    out_dir.mkdir(parents=True, exist_ok=True)
    api = sh("getprop ro.build.version.sdk")

    stage("install")(lambda: check_install(sys.argv[1]))
    stage("every section shows")(check_sections)
    stage("licences show")(check_licences)
    stage("rotate and come back")(check_rotation)
    stage("accessibility service starts")(check_service)
    stage("opens an app")(expect("open Settings", "✓ open Settings"))
    stage("refuses an unknown command")(expect("dance now", "I don't know that command"))
    stage("random taps in the app")(check_random_taps)

    failed = [(name, problem) for name, problem in results if problem]
    summary = [f"Android API {api}: {len(results) - len(failed)}/{len(results)} stages passed"]
    summary += [f"{'FAIL' if problem else 'ok  '} {name}" for name, problem in results]
    print("\n" + "\n".join(summary))
    details = "".join(f"\n\n--- {name}\n{problem}" for name, problem in failed)
    (out_dir / "summary.txt").write_text("\n".join(summary) + details + "\n", encoding="utf-8")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
