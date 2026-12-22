plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-test-fixtures`
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:commands"))
    implementation(libs.coroutines.core)
    testFixturesImplementation(libs.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
