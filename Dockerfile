# ERA Analyst 0.11.0: образ выполнения по образцу bin/docker/Dockerfile Metabase v0.64.13
# (Temurin 25 JRE на Alpine, run_metabase.sh из upstream). metabase.jar собирается из исходников
# Metabase OSS v0.64.13 с изменениями ERA (analyst/build.sh), каталог enterprise/ не входит в сборку.
FROM eclipse-temurin:25-jre-alpine

ENV FC_LANG=en-US LC_CTYPE=en_US.UTF-8

# 0.13.0: версия ERA Analyst в образ не зашивается (ни ARG, ни метка): её задаёт стенд при запуске
# (MB_ERA_VERSION из VERSION стенда), поэтому принятый образ rc выпускается как GA без пересборки.
ARG GIT_COMMIT_SHA
ENV GIT_COMMIT_SHA=${GIT_COMMIT_SHA}

COPY DigiCertGlobalRootG2.crt.pem /app/certs/DigiCertGlobalRootG2.crt.pem

# Шрифты Noto с кириллицей нужны для PDF и PNG выгрузок; curl - для healthcheck.
RUN apk add -U bash fontconfig curl font-noto java-cacerts && \
    apk upgrade && \
    rm -rf /var/cache/apk/* && \
    /opt/java/openjdk/bin/keytool -noprompt -import -trustcacerts -alias azure-cert \
      -file /app/certs/DigiCertGlobalRootG2.crt.pem -keystore /etc/ssl/certs/java/cacerts \
      -keypass changeit -storepass changeit && \
    mkdir -p /plugins && chmod a+rwx /plugins

COPY blocked.certs /app/certs/
RUN cat /app/certs/blocked.certs >> /opt/java/openjdk/lib/security/blocked.certs

COPY metabase.jar run_metabase.sh /app/
COPY LICENSE.txt LICENSE-AGPL.txt /app/licenses/

LABEL org.opencontainers.image.title="ERA Analyst" \
      org.opencontainers.image.description="Metabase OSS v0.64.13 с входом через ERA Guardian и брендингом ERA" \
      org.opencontainers.image.licenses="AGPL-3.0-only" \
      org.opencontainers.image.base.name="eclipse-temurin:25-jre-alpine"

EXPOSE 3000
HEALTHCHECK --interval=15s --timeout=5s --start-period=240s --retries=10 \
  CMD curl -fsS http://127.0.0.1:3000/api/health || exit 1

ENTRYPOINT ["/app/run_metabase.sh"]
