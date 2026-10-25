# --- Build stage ---
# VAPT remediation (RVAPT-L4/SEC-022): pinned by digest, not a floating tag - resolved from the
# real registry at remediation time (docker buildx imagetools inspect maven:3.9-eclipse-temurin-21)
# rather than guessed. The tag is kept in a comment for humans; re-resolve and update the digest
# deliberately (not via drive-by edit) when a newer base image is actually wanted.
FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B clean package -DskipTests

# --- Run stage ---
# VAPT remediation (RVAPT-L4/SEC-022): same digest-pinning rationale as the build stage above -
# resolved from docker buildx imagetools inspect eclipse-temurin:21-jre-jammy.
FROM eclipse-temurin:21-jre-jammy@sha256:affcab5356e1270ac35d2361ee83135af2f03e8d580eca78a6d5d6fdbf048db0
WORKDIR /app
# Devanagari-capable font for bilingual (Hindi/English) PDF orders (movement lifecycle) - fonts-lohit-deva
# is a small, openly-licensed (OFL) Debian package, installed at build time rather than committing any
# font binary into the repo (Windows-bundled fonts like Nirmala UI are proprietary and not redistributable).
# PdfHeaderFooterHelper looks for it at /usr/share/fonts/truetype/lohit-devanagari/Lohit-Devanagari.ttf and
# degrades gracefully (English-only, no exception) if this layer is ever removed.
# curl added alongside fonts-lohit-deva in this same layer, for the HEALTHCHECK below only.
RUN apt-get update && apt-get install -y --no-install-recommends fonts-lohit-deva curl && rm -rf /var/lib/apt/lists/*
RUN useradd --system --no-create-home appuser
COPY --from=build /app/target/hrms-backend-*.jar app.jar
USER appuser
EXPOSE 8080
# VAPT remediation (RVAPT-L5): a standalone container-level check (ECS/ALB already health-check
# this independently via infra/main.tf, but the image itself had no check of its own - e.g. for a
# plain `docker run` outside ECS). /api/ping is the existing lightweight sanity endpoint (CLAUDE.md),
# not /actuator/health, to avoid depending on actuator's own DB-connectivity checks here.
HEALTHCHECK --interval=30s --timeout=3s --start-period=30s --retries=3 \
    CMD curl -f http://localhost:8080/api/ping || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
