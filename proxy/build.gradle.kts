plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

application {
    mainClass.set("app.skydive.proxy.MainKt")
}

dependencies {
    implementation(project(":agent"))
    implementation(libs.anthropic)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.certificates)
    implementation(libs.zxing)
    implementation(libs.ktor.server.negotiation)
    implementation(libs.ktor.serialization.json)
    runtimeOnly(libs.slf4j.simple)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.ktor.server.test)
}

distributions {
    main {
        distributionBaseName = "skydive-server"
        contents { from("start.ps1", "start.cmd") }
    }
}
