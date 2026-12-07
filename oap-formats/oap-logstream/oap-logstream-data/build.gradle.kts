plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-logstream"))
    testImplementation(project(":oap-stdlib-test"))
}
