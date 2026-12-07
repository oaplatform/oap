plugins {
    id("oap.antlr-convention")
}

oapAntlr {
    packageName = "oap.application.cli"
}

dependencies {
    api(project(":oap-stdlib"))
    api(libs.antlr4.runtime)
    testImplementation(project(":oap-stdlib-test"))
}
