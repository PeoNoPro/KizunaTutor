# Stage 1: Build Spring Boot backend JAR
FROM maven:3.9-eclipse-temurin-17 AS builder
WORKDIR /build

COPY pom.xml ./
COPY backend/pom.xml ./backend/pom.xml
RUN mvn -B -pl backend -am dependency:go-offline

COPY backend/src ./backend/src
RUN mvn -B -pl backend -am package -DskipTests

# Stage 2: Runtime (JRE 17 + Node.js 20)
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates gnupg \
    && mkdir -p /etc/apt/keyrings \
    && curl -fsSL https://deb.nodesource.com/gpgkey/nodesource-repo.gpg.key | gpg --dearmor -o /etc/apt/keyrings/nodesource.gpg \
    && echo "deb [signed-by=/etc/apt/keyrings/nodesource.gpg] https://deb.nodesource.com/node_20.x nodistro main" > /etc/apt/sources.list.d/nodesource.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends nodejs \
    && rm -rf /var/lib/apt/lists/*

COPY --from=builder /build/backend/target/kizuna-backend-*.jar /app/backend.jar

COPY frontend/package*.json /app/frontend/
RUN cd /app/frontend && (npm ci --omit=dev || npm install --omit=dev)

COPY frontend /app/frontend
COPY docker-entrypoint.sh /app/docker-entrypoint.sh
RUN sed -i 's/\r$//' /app/docker-entrypoint.sh && chmod +x /app/docker-entrypoint.sh

ENV BACKEND_PORT=8085
EXPOSE 3000

ENTRYPOINT ["/app/docker-entrypoint.sh"]
