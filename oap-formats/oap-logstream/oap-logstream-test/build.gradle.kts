plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-logstream-net-server"))
    api(project(":oap-logstream-data"))
    api(project(":oap-logstream-net-client"))
    api(project(":oap-stdlib"))
    api(project(":oap-stdlib-test"))
    api(project(":oap-template-test"))
    api(libs.commons.csv)
    api(project(":oap-storage-cloud-test"))
}
