plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-mail"))
    api(project(":oap-mail-mongo"))
    api(project(":oap-stdlib-test"))
    api(project(":oap-storage-mongo-test"))

    testImplementation(libs.greenmail)
}
