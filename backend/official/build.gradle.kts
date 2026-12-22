plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":agent"))
    implementation(libs.okhttp)
    testImplementation(project(":proxy"))
    testImplementation(libs.ktor.server.netty)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
