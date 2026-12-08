# syntax=docker/dockerfile:1

# Etapa 1: compila o jar com o JDK. O cache do Gradle fica num cache mount do BuildKit,
# então só a primeira build baixa as dependências.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY src ./src
RUN --mount=type=cache,target=/root/.gradle \
    chmod +x gradlew && ./gradlew bootJar --no-daemon --console=plain
# Separa o jar em camadas: dependências mudam pouco e ficam em cache; o código muda sempre.
RUN java -Djarmode=tools -jar build/libs/app.jar extract --layers --destination extracted

# Etapa 2: só o JRE e as camadas da aplicação, rodando com um usuário sem privilégios.
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER app
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "app.jar"]
