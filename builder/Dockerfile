# Сборочное окружение ERA Analyst: как стадия builder в Dockerfile Metabase v0.64.13
# (node 22, Temurin 25, Clojure CLI 1.12.0.1488, bun), но на Debian 12: у bullseye из образа upstream
# архив security-обновлений к декабрю 2026 года уже недоступен (404). Исходники монтируются в /src,
# кэши зависимостей - тома /root/.m2, /root/.gitlibs, /root/.bun.
FROM node:22-bookworm
RUN apt-get update && apt-get install -y wget apt-transport-https gpg curl git \
    && wget -qO - https://packages.adoptium.net/artifactory/api/gpg/key/public | gpg --dearmor > /etc/apt/trusted.gpg.d/adoptium.gpg \
    && echo "deb https://packages.adoptium.net/artifactory/deb $(awk -F= '/^VERSION_CODENAME/{print$2}' /etc/os-release) main" > /etc/apt/sources.list.d/adoptium.list \
    && apt-get update && apt-get install -y temurin-25-jdk \
    && curl -fsSLO https://download.clojure.org/install/linux-install-1.12.0.1488.sh \
    && chmod +x linux-install-1.12.0.1488.sh && ./linux-install-1.12.0.1488.sh && rm linux-install-1.12.0.1488.sh \
    && curl -LsSf https://astral.sh/uv/install.sh | sh \
    && npm install -g bun \
    && rm -rf /var/lib/apt/lists/*
ENV PATH="/root/.local/bin:$PATH"
RUN git config --global --add safe.directory '*'
WORKDIR /src
