# syntax=docker/dockerfile:1.10
# The PrintScript libraries live in GitHub Packages, which requires a token
# with read:packages even for public packages. Pass it as BuildKit secrets:
#   docker build --secret id=gpr_user,env=GITHUB_ACTOR \
#                --secret id=gpr_key,env=GITHUB_TOKEN -t printscript-service .
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
# Strip CRLF in case the repo was checked out on Windows
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew
COPY src src
RUN --mount=type=secret,id=gpr_user,env=GITHUB_ACTOR \
    --mount=type=secret,id=gpr_key,env=GITHUB_TOKEN \
    ./gradlew --no-daemon bootJar

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/build/libs/*-SNAPSHOT.jar app.jar
USER app
ENV SERVER_ADDRESS=0.0.0.0
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
