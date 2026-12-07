plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-jpath"))
    api(project(":oap-ws"))
    testImplementation(project(":oap-ws-test"))
    testImplementation(project(":oap-stdlib-test"))
    api(libs.velocity.engine.core)
}
