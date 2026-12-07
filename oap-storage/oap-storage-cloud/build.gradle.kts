plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    testImplementation(project(":oap-stdlib-test"))
}
