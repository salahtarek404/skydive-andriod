plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":core:model"))
    api(project(":core:safety"))
    api(libs.coroutines.core)
    api(libs.serialization.json)
    testImplementation(testFixtures(project(":core:safety")))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
