plugins {
    jacoco
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.spring") version "2.3.21"
    id("org.springframework.boot") version "4.1.3"
    id("io.spring.dependency-management") version "1.1.7"
}
group = "com.snippetsearcher"
version = "0.0.1-SNAPSHOT"
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
repositories {
    mavenCentral()

    maven {
        name = "GitHubPackages"

        url = uri(
            "https://maven.pkg.github.com/ingsis26-g14/printScript"
        )

        credentials {
            username = providers.gradleProperty("gpr.user")
                .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                .orNull

            password = providers.gradleProperty("gpr.key")
                .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                .orNull
        }

        content {
            includeGroup("io.github.ingsis26-g14")
        }
    }
}
val printScriptVersion = "1.1.5"
dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-websocket")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("tools.jackson.module:jackson-module-kotlin")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    implementation("io.github.ingsis26-g14:printscript-common:${printScriptVersion}")
    implementation("io.github.ingsis26-g14:printscript-api:${printScriptVersion}")
    implementation("io.github.ingsis26-g14:printscript-lexer:${printScriptVersion}")
    implementation("io.github.ingsis26-g14:printscript-parser:${printScriptVersion}")
    implementation("io.github.ingsis26-g14:printscript-validator:${printScriptVersion}")
    implementation("io.github.ingsis26-g14:printscript-interpreter:${printScriptVersion}")
    implementation("io.github.ingsis26-g14:printscript-formatter:${printScriptVersion}")
    implementation("io.github.ingsis26-g14:printscript-linter:${printScriptVersion}")
}
kotlin { compilerOptions { freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property") } }
tasks.withType<Test> { useJUnitPlatform() }

tasks.processResources {
    inputs.property("printScriptVersion", printScriptVersion)

    filesMatching("printscript-engine.properties") {
        expand(mapOf("printScriptVersion" to printScriptVersion))
    }
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    violationRules {
        rule {
            // Detect an empty coverage run without inventing a course percentage.
            limit {
                counter = "LINE"
                value = "COVEREDCOUNT"
                minimum = "1".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(tasks.jacocoTestReport, tasks.jacocoTestCoverageVerification)
}
