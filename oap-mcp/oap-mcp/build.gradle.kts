plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-application-annotation"))
    api(project(":oap-ws-sso"))
    api(libs.mcp.core)
    api(libs.mcp.json.jackson3)
}
