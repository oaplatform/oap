plugins {
    id("oap.java-convention")
}

dependencies {
    api(libs.totp)
    api(project(":oap-ws-sso-api"))
}
