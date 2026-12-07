plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib-test"))
    api(project(":oap-storage-cloud"))
    api(project(":oap-storage-cloud-aws-s3"))
    api(project(":oap-storage-cloud-ftp"))
    api(project(":oap-storage-cloud-smb"))
    api(libs.ftpserver.core)
    api(libs.testcontainers.core)
    api(libs.testcontainers.localstack) {
        exclude(group = "org.testcontainers", module = "testcontainers")
    }
}
