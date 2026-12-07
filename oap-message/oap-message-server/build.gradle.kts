plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-message-common"))
    testImplementation(project(":oap-stdlib-test"))
}
