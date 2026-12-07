plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-storage"))
    api(libs.mongodb.driver.sync)
    api(libs.commons.exec)
    api(libs.flamingock.community) {
        exclude(group = "io.flamingock", module = "flamingock-couchbase-targetsystem")
        exclude(group = "io.flamingock", module = "flamingock-couchbase-auditstore")
        exclude(group = "io.flamingock", module = "flamingock-dynamodb-targetsystem")
        exclude(group = "io.flamingock", module = "flamingock-dynamodb-auditstore")
        exclude(group = "io.flamingock", module = "flamingock-sql-targetsystem")
        exclude(group = "io.flamingock", module = "flamingock-sql-auditstore")
        exclude(group = "io.flamingock", module = "flamingock-mongodb-springdata-targetsystem")
    }
    testImplementation(project(":oap-stdlib-test"))
}
