plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-statsdb-common"))
    api(project(":oap-message-client"))
}
