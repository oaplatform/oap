import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    testImplementation(project(":oap-stdlib-test"))
}

aiDoc("oap-formats/oap-json/README.md", "oap-json.md")
