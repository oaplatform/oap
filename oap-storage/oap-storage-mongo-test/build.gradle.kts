plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-storage-mongo"))
    api(project(":oap-stdlib-test"))
    api(libs.mongo.java.server)
    annotationProcessor(libs.flamingock.processor)
    testAnnotationProcessor(libs.flamingock.processor)
}
