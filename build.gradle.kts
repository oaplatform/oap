import java.util.Properties

/*
 * TeamCity: sets the build number and the oap.project.version* parameters (the former version.sh).
 *
 *   ./gradlew teamcityVersion -Pbuild.counter=%build.counter%
 *
 * master:   oap.project.version.branch = <version>,                       buildNumber = <version>
 * <branch>: oap.project.version.branch = <version>-<branch>-<counter>,    buildNumber = <version>-<branch>-<counter>
 */
tasks.register( "teamcityVersion" ) {
    group = "teamcity"
    description = "Prints TeamCity service messages with the build number and version parameters (-Pbuild.counter=<n>)"

    val projectName = "oap"
    val propertiesFile = layout.projectDirectory.file( "gradle.properties" ).asFile
    val buildCounter = providers.gradleProperty( "build.counter" )
    val git = providers.exec {
        commandLine( "git", "rev-parse", "--abbrev-ref", "HEAD" )
        workingDir = rootDir
        isIgnoreExitValue = true
    }
    val gitExitValue = git.result.map { it.exitValue }
    val gitBranch = git.standardOutput.asText.map { it.trim() }

    doLast {
        fun escape( value: String ) = value
            .replace( "|", "||" ).replace( "'", "|'" ).replace( "[", "|[" ).replace( "]", "|]" )
            .replace( "\r", "|r" ).replace( "\n", "|n" )

        val counter = buildCounter.orNull?.takeIf { it.isNotBlank() }
            ?: throw GradleException( "build.counter is required: ./gradlew teamcityVersion -Pbuild.counter=<n>" )

        // the version from gradle.properties as is, a -Pversion=... override does not apply
        val version = Properties().apply { propertiesFile.reader().use { load( it ) } }.getProperty( "version" )
            ?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw GradleException( "version is not set in $propertiesFile" )

        if( gitExitValue.get() != 0 ) throw GradleException( "git rev-parse --abbrev-ref HEAD failed in $rootDir" )
        val branch = gitBranch.get()
        if( branch == "HEAD" ) throw GradleException( "detached HEAD: cannot determine the git branch, check out the branch before teamcityVersion" )

        val branchSuffix = if( branch == "master" || branch == "refs/heads/master" ) "" else "-$branch"
        val counterSuffix = if( branchSuffix.isEmpty() ) "" else "-$counter"

        println( "##teamcity[setParameter name='oap.project.name' value='${escape( projectName )}']" )
        println( "##teamcity[setParameter name='$projectName.project.version' value='${escape( version )}']" )
        val branchVersion = "$version$branchSuffix$counterSuffix"
        println( "##teamcity[setParameter name='oap.project.version.branch' value='${escape( branchVersion )}']" )
        println( "##teamcity[buildNumber '${escape( branchVersion )}']" )
    }
}
