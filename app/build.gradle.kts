plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "app.skydive.android"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.skydive.android"
        minSdk = 30
        targetSdk = 36
        versionCode = 26
        versionName = "0.8.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/licenses"))
}

/** Puts the licence texts in the app, so the About screen always shows the real files. */
val copyLicenses by tasks.registering(Sync::class) {
    from(rootProject.file("LICENSE")) { rename { "Apache-2.0.txt" } }
    from(rootProject.file("NOTICE")) { rename { "NOTICE.txt" } }
    from(rootProject.file("licenses/Diva-MIT.txt"))
    into(layout.buildDirectory.dir("generated/licenses/licenses"))
}

tasks.named("preBuild") { dependsOn(copyLicenses) }

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:commands"))
    implementation(project(":core:safety"))
    implementation(project(":device:accessibility"))
    implementation(project(":device:voice"))
    implementation(project(":agent"))
    implementation(project(":backend:official"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    testImplementation(testFixtures(project(":core:safety")))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
