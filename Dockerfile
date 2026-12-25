# ---------- Kitchen 1: BUILD the app ----------
# A box that already has Maven and Java 21 (JDK = Java plus the compiler).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app

# Copy only pom.xml first and download the libraries.
# Docker remembers each step (a "layer"). Libraries change rarely, so on the next build
# this slow download is skipped unless pom.xml changed.
# maven-settings.xml: download from Google's mirror of Maven Central (Render's shared build
# servers got "429 Too Many Requests" from Maven Central itself).
COPY pom.xml maven-settings.xml ./
RUN mvn -q -s maven-settings.xml dependency:go-offline

# Now copy our code and build the jar.
# -DskipTests: the tests need PostgreSQL and Redis, which don't exist inside this build box.
# We run the tests on the laptop instead (.\mvnw test).
COPY src ./src
RUN mvn -q -s maven-settings.xml package -DskipTests

# ---------- Kitchen 2: RUN the app ----------
# A small, clean box: only Java 21 to RUN code (JRE, no compiler, no Maven).
FROM eclipse-temurin:21-jre
WORKDIR /app

# Don't run as the all-powerful root user: if someone ever broke in, they'd have less power.
RUN useradd --system --create-home seatrush
USER seatrush

# Take ONLY the finished jar from kitchen 1. The build tools stay behind.
COPY --from=build /app/target/seatrush-0.0.1-SNAPSHOT.jar app.jar

# The app listens on 8080 (Render tells us the real port through the PORT variable, see step 2).
EXPOSE 8080

# -XX:MaxRAMPercentage=75: use at most 75% of the box's memory for Java (free plan = small box).
# -Duser.timezone=UTC: same reason as in pom.xml, PostgreSQL rejects the old "Asia/Calcutta" name.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Duser.timezone=UTC", "-jar", "app.jar"]
