# Optimized Dockerfile for Spring Boot 3.3.0 with AppCDS, fast-boot flags, and Azure SQL support, Java 17
# Stage 1: Build & Extract Layers
FROM maven:3.9-eclipse-temurin-17-alpine AS builder
WORKDIR /app

# Copy pom.xml and download dependencies (cacheable layer)
COPY pom.xml .
RUN mvn dependency:go-offline -B

# Copy source code and build
# Copy source code and build
COPY . .
RUN mvn clean package -DskipTests -DskipITs && \
    cp target/*.jar application.jar && \
    java -Djarmode=tools -jar application.jar extract --layers --destination extracted


# Extract Spring Boot 3.3.0 layers for faster ghcr.io pulls & CDS
RUN java -Djarmode=tools -jar target/*.jar extract --layers --destination extracted

# Stage 2: Runtime
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Install curl for healthcheck
RUN apk add --no-cache curl

# Create non-root user
RUN addgroup -g 1001 appuser && adduser -D -u 1001 -G appuser appuser

# Copy extracted layers in order of least-to-most frequently changed
COPY --from=builder --chown=appuser:appuser /app/extracted/dependencies/ ./
COPY --from=builder --chown=appuser:appuser /app/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=appuser:appuser /app/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=appuser:appuser /app/extracted/application/ ./

# Create logs directory and set permissions
RUN mkdir -p /app/logs && chown -R appuser:appuser /app

# Switch to non-root user
USER appuser

# Generate AppCDS archive at build time (skips DB & Flyway during training run)
RUN java -XX:ArchiveClassesAtExit=application.jsa \
  -Dspring.context.exit=onRefresh \
  -Dspring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration \
  -jar application.jar || true

# Expose port
EXPOSE 8081

# Allow 120s start-period for Azure SQL wake-up (~60s) + Flyway check
HEALTHCHECK --interval=15s --timeout=5s --start-period=120s --retries=3 \
  CMD curl -fsS http://localhost:8081/actuator/health/liveness || exit 1

# Run directly with AppCDS + Java 17 fast-boot flags
ENTRYPOINT ["java", \
  "-XX:SharedArchiveFile=application.jsa", \
  "-XX:+TieredCompilation", \
  "-XX:TieredStopAtLevel=1", \
  "-XX:MaxRAMPercentage=75.0", \
  "-Dspring.jmx.enabled=false", \
  "-Dspring.main.lazy-initialization=true", \
  "-Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false", \
  "-Dspring.jpa.properties.hibernate.dialect=org.hibernate.dialect.SQLServerDialect", \
  "-jar", "application.jar"]