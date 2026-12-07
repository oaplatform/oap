plugins {
    id("oap.antlr-convention")
}

oapAntlr {
    packageName = "oap.template"
    useLib = true
}

dependencies {
    api(project(":oap-stdlib"))
    testImplementation(project(":oap-stdlib-test"))
}
