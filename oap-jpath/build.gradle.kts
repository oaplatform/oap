plugins {
    id("oap.antlr-convention")
}

oapAntlr {
    packageName = "oap.jpath"
}

dependencies {
    api(project(":oap-stdlib"))
    testImplementation(project(":oap-stdlib-test"))
    api(libs.antlr4.runtime)
}
