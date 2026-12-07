plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-logstream-data"))
    api(project(":oap-template"))
    testImplementation(project(":oap-stdlib-test"))
}
