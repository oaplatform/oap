plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-ws"))
    api(project(":oap-ws-openapi-annotations"))
    testImplementation(project(":oap-ws-test"))
    api(project(":oap-ws-api-api"))
    api(project(":oap-ws-sso"))
    api(libs.swagger.core)
    api(libs.asm.core)
    api(libs.asm.tree)
    api(libs.asm.analysis)
}
