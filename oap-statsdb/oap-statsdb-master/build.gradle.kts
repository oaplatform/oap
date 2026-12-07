plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-statsdb-common"))
    api(project(":oap-stdlib"))
    api(project(":oap-message-server"))
    api(project(":oap-storage-mongo"))
}
