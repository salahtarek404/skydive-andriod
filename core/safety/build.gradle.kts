plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-test-fixtures`
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:commands"))
    implementation(libs.coroutines.core)
    implementation(libs.serialization.json)
    testFixturesImplementation(libs.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
