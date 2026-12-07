plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-storage-cloud"))
    api(libs.commons.net)
    api(libs.commons.pool2)
}
