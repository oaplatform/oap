plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-logstream"))
    api(project(":oap-message-server"))
}
