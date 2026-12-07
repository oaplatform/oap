import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-template"))
    api(project(":oap-message-common"))
    api(project(":oap-tsv"))
    api(project(":oap-storage-cloud"))
    api(libs.velocity.engine.core)
}

aiDoc("oap-formats/oap-logstream/README.md", "oap-logstream.md")
aiDoc("oap-formats/oap-logstream/docs/RowBinaryObjectLogger.md", "RowBinaryObjectLogger.md")
