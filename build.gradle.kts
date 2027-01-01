plugins {
    java
    id("biz.aQute.bnd.builder") version "7.2.1"
    id("com.diffplug.spotless") version "6.25.0"
}

group = "ai.automatio"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://nrnb-nexus.ucsd.edu/repository/cytoscape_releases/") {
        content { includeGroup("org.cytoscape") }
    }
}

// What Cytoscape does not have and the app therefore carries.
val embed by configurations.creating
configurations.implementation { extendsFrom(embed) }

val cytoscape = "3.10.0"
val cytoscapeApis =
    listOf("application", "io", "model", "service", "swing-application", "swing-util", "util", "viewmodel", "work")

dependencies {
    embed("com.google.code.gson:gson:2.15.0") { isTransitive = false }
    embed("org.commonmark:commonmark:0.33.0")
    embed("org.commonmark:commonmark-ext-gfm-tables:0.33.0")
    embed("org.commonmark:commonmark-ext-autolink:0.33.0")
    for (api in cytoscapeApis) {
        compileOnly("org.cytoscape:$api-api:$cytoscape") { isTransitive = false }
        testImplementation("org.cytoscape:$api-api:$cytoscape") { isTransitive = false }
    }
    for (api in listOf("event", "presentation", "session", "property")) {
        compileOnly("org.cytoscape:$api-api:$cytoscape") { isTransitive = false }
    }
    compileOnly("org.osgi:org.osgi.core:6.0.0")
    compileOnly("org.slf4j:slf4j-api:1.7.36")

    testImplementation(platform("org.junit:junit-bom:5.14.5"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.slf4j:slf4j-nop:1.7.36")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile> {
    options.release = 17
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:deprecation,unchecked,rawtypes,cast,fallthrough,static", "-Werror"))
}

tasks.test { useJUnitPlatform() }

spotless {
    java {
        googleJavaFormat("1.25.2").aosp()
        licenseHeader("// Copyright (c) 2027 Automatio OÜ\n// SPDX-License-Identifier: MIT\n\n")
    }
    kotlinGradle { ktlint() }
}

tasks.jar {
    from(embed.elements.map { files -> files.map { zipTree(it) } }) {
        exclude("META-INF/MANIFEST.MF", "META-INF/maven/**", "META-INF/versions/**", "**/module-info.class")
        // Both libraries have a file of this name.
        rename("LICENSE.txt", "LICENSE-commonmark.txt")
    }
    from(files("LICENSE", "THIRD-PARTY.txt")) { into("META-INF") }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    bundle {
        bnd(
            """
            Bundle-Name: Automatio
            Bundle-SymbolicName: ai.automatio.cytoscape
            Bundle-Version: ${project.version}
            Bundle-Activator: ai.automatio.cytoscape.internal.CyActivator
            Bundle-Vendor: Automatio
            Bundle-DocURL: https://github.com/automatio-co/automatio-cytoscape
            Import-Package: !com.google.errorprone.*,!sun.misc,org.cytoscape.*;version="[3.10,4)",*
            -exportcontents:
            -removeheaders: Created-By,Bnd-LastModified,Tool
            """.trimIndent(),
        )
    }
}
