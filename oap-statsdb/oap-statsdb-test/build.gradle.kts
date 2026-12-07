plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-statsdb-master"))
    api(project(":oap-statsdb-node"))
    api(project(":oap-storage-mongo-test"))
    api(project(":oap-message-test"))
}
