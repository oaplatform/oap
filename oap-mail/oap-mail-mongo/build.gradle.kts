plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-mail"))
    api(project(":oap-storage-mongo"))
}
