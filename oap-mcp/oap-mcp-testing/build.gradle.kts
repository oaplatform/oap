plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-mcp"))
    api(project(":oap-mcp-admin"))
    testImplementation(project(":oap-application-test"))
    testImplementation(project(":oap-ws-sso-api"))
}
