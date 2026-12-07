plugins{
    `java-library`
}

group = "crystal.blender"
version = "1.0.0"

val mindustryVersion = providers.gradleProperty("mindustryVersion").getOrElse("latest")
val mindustrySource = if(mindustryVersion == "latest"){
    "Anuken/Mindustry/releases/latest/download/dependencies.jar"
}else{
    "Anuken/Mindustry/releases/download/[revision]/dependencies.jar"
}

repositories{
    ivy {
        url = uri("https://github.com")
        patternLayout {
            artifact(mindustrySource)
            metadataSources { artifact() }
        }
        content {
            includeVersion("Anuken", "Mindustry", mindustryVersion)
        }
    }
    mavenCentral()
}

dependencies{
    compileOnly("Anuken:Mindustry:$mindustryVersion")
}

tasks.named<Jar>("jar"){
    archiveFileName = "blender-s3df.jar"
    manifest {
        attributes(
            "Implementation-Title" to "Blender S3DF Runtime",
            "Implementation-Version" to project.version
        )
    }
}
