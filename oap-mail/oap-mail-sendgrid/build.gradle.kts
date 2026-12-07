plugins {
    id("oap.java-convention")
}

dependencies {
    testImplementation(project(":oap-stdlib-test"))
    api(project(":oap-mail"))
}
