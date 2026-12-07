plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-storage-cloud"))
    api(libs.jcifs.ng)
}
