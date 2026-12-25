# The image Amethyst's container workstreams run in: Ubuntu 24.04 with the toolchains Claude Code on
# the web's image lists (code.claude.com/docs, cloud-environments, read 2026-11-30), built for this
# computer's architecture. Docker is left out for now. The agent runs as root, as on the web
# (IS_SANDBOX lets Claude Code take bypassPermissions there); the container is the boundary.
# Built by the app (EnvironmentImages); `check-tools` lists what is installed.
FROM ubuntu:24.04

ARG DEBIAN_FRONTEND=noninteractive
ENV LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    IS_SANDBOX=1 \
    DISABLE_AUTOUPDATER=1 \
    ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    JAVA_HOME=/usr/lib/jvm/java-25-openjdk \
    GRADLE_HOME=/opt/gradle \
    CARGO_HOME=/opt/cargo \
    RUSTUP_HOME=/opt/rustup \
    PATH=/root/.local/bin:/opt/node22/bin:/opt/gradle/bin:/opt/cargo/bin:/opt/android-sdk/cmdline-tools/latest/bin:/opt/android-sdk/platform-tools:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

# The base system, languages from Ubuntu, databases, and what tools/desktop-run needs (Xvfb, fonts).
RUN apt-get update && apt-get install -y --no-install-recommends \
      ca-certificates curl wget gnupg git git-lfs openssh-client sudo procps psmisc util-linux less \
      unzip zip xz-utils bzip2 file jq ripgrep tmux vim nano locales tzdata \
      build-essential gcc g++ clang cmake ninja-build pkg-config autoconf automake libtool \
      python3 python3-pip python3-venv python3-dev pipx \
      ruby-full ruby-bundler \
      php8.3-cli php8.3-mbstring php8.3-xml php8.3-curl php8.3-zip composer \
      openjdk-25-jdk-headless maven \
      golang-go \
      postgresql-16 postgresql-client-16 redis-server \
      xvfb xauth libgl1 libfontconfig1 libxrender1 libxtst6 libxi6 libxrandr2 fonts-dejavu-core fonts-noto-color-emoji \
    && rm -rf /var/lib/apt/lists/* \
    # JDK 25, the one Amethyst's CI builds on (the web image has 21). Ubuntu's maven still pulls in
    # its default JRE (21), which nothing uses: JAVA_HOME, `java` and mvn all run on 25. One
    # JAVA_HOME for both architectures, and the amd64 name on arm64 too, for hooks that name it.
    && arch="$(dpkg --print-architecture)" \
    && ln -s "/usr/lib/jvm/java-25-openjdk-$arch" /usr/lib/jvm/java-25-openjdk \
    && { [ "$arch" = amd64 ] || ln -s "/usr/lib/jvm/java-25-openjdk-$arch" /usr/lib/jvm/java-25-openjdk-amd64; }

# GitHub CLI, from GitHub's own apt repository.
RUN curl -fsSL https://cli.github.com/packages/githubcli-archive-keyring.gpg -o /usr/share/keyrings/githubcli-archive-keyring.gpg \
    && echo "deb [arch=$(dpkg --print-architecture) signed-by=/usr/share/keyrings/githubcli-archive-keyring.gpg] https://cli.github.com/packages stable main" > /etc/apt/sources.list.d/github-cli.list \
    && apt-get update && apt-get install -y --no-install-recommends gh && rm -rf /var/lib/apt/lists/*

# Node 20, 21 and 22 in /opt/node<major>, 22 on the PATH, as on the web; with yarn, pnpm and the linters.
RUN set -e; case "$(uname -m)" in x86_64) a=x64 ;; aarch64) a=arm64 ;; esac; \
    for major in 20 21 22; do \
      base="https://nodejs.org/dist/latest-v${major}.x"; \
      file="$(curl -fsSL "$base/SHASUMS256.txt" | awk '{print $2}' | grep "linux-${a}.tar.xz$")"; \
      curl -fsSL "$base/$file" -o /tmp/node.tar.xz; \
      curl -fsSL "$base/SHASUMS256.txt" | grep " $file\$" | sed "s|$file|/tmp/node.tar.xz|" | sha256sum -c -; \
      mkdir -p "/opt/node$major" && tar -xJf /tmp/node.tar.xz -C "/opt/node$major" --strip-components=1 && rm /tmp/node.tar.xz; \
    done; \
    npm install -g yarn pnpm eslint prettier @openai/codex

# Bun, uv, poetry and the Python tools the web lists.
RUN curl -fsSL https://bun.sh/install | BUN_INSTALL=/opt/bun bash && ln -s /opt/bun/bin/bun /usr/local/bin/bun \
    && PIPX_HOME=/opt/pipx PIPX_BIN_DIR=/usr/local/bin sh -c 'for p in uv poetry black mypy pytest ruff; do pipx install "$p"; done'

# Rust, through rustup.
RUN curl -fsSL https://sh.rustup.rs | sh -s -- -y --profile minimal --no-modify-path && chmod -R a+rwX /opt/cargo /opt/rustup

# Gradle (the current release) and yq.
RUN set -e; url="$(curl -fsSL https://services.gradle.org/versions/current | jq -r .downloadUrl)"; \
    curl -fsSL "$url" -o /tmp/gradle.zip && unzip -q /tmp/gradle.zip -d /opt && mv /opt/gradle-* /opt/gradle && rm /tmp/gradle.zip; \
    curl -fsSL "https://github.com/mikefarah/yq/releases/latest/download/yq_linux_$(dpkg --print-architecture)" -o /usr/local/bin/yq && chmod +x /usr/local/bin/yq

# Chrome for Testing where Google builds it (x86_64); Playwright's Chromium on arm64, where it doesn't.
RUN set -e; if [ "$(uname -m)" = x86_64 ]; then \
      cd /opt && npx -y @puppeteer/browsers install chrome@stable --path /opt/chrome >/tmp/chrome.txt \
      && ln -s "$(awk '{print $2}' /tmp/chrome.txt | tail -1)" /usr/bin/google-chrome; \
    else \
      PLAYWRIGHT_BROWSERS_PATH=/opt/chrome npx -y playwright install --with-deps chromium \
      && ln -s "$(ls -d /opt/chrome/chromium-*/chrome-linux*/chrome | head -1)" /usr/bin/google-chrome; \
    fi; rm -rf /var/lib/apt/lists/* /root/.npm
ENV CHROME_PATH=/usr/bin/google-chrome

# On arm64: x86_64 system libraries, so the Linux SDK tools Google builds only for x86_64 (adb, aapt2)
# run under the runtime's x86 emulation (Rosetta in Docker Desktop and OrbStack).
RUN set -e; if [ "$(dpkg --print-architecture)" = arm64 ]; then \
      sed -i 's/^Types: deb$/Types: deb\nArchitectures: arm64/' /etc/apt/sources.list.d/ubuntu.sources \
      && printf 'Types: deb\nURIs: http://archive.ubuntu.com/ubuntu\nSuites: noble noble-updates noble-security\nComponents: main universe\nArchitectures: amd64\nSigned-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg\n' > /etc/apt/sources.list.d/ubuntu-amd64.sources \
      && dpkg --add-architecture amd64 && apt-get update \
      && apt-get install -y --no-install-recommends libc6:amd64 libstdc++6:amd64 zlib1g:amd64 libgcc-s1:amd64 \
      && rm -rf /var/lib/apt/lists/*; \
    fi

# The Android command-line tools and platform tools, licenses accepted.
RUN set -e; mkdir -p /opt/android-sdk/cmdline-tools \
    && curl -fsSL https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip -o /tmp/clt.zip \
    && unzip -q /tmp/clt.zip -d /opt/android-sdk/cmdline-tools && mv /opt/android-sdk/cmdline-tools/cmdline-tools /opt/android-sdk/cmdline-tools/latest && rm /tmp/clt.zip \
    && yes | sdkmanager --licenses >/dev/null \
    && sdkmanager "platform-tools" >/dev/null

# Claude Code, through its native installer.
RUN curl -fsSL https://claude.ai/install.sh | bash && claude --version

# What a Compose desktop app loads on Xvfb (tools/desktop-run): Skiko's EGL, and GStreamer for video players;
# and what the device panel shows and drives that display with: ffmpeg's x11grab, xdotool.
RUN apt-get update && apt-get install -y --no-install-recommends libegl1 libgles2 libgbm1 \
      libgstreamer1.0-0 libgstreamer-plugins-base1.0-0 gstreamer1.0-plugins-base gstreamer1.0-plugins-good gstreamer1.0-libav \
      ffmpeg xdotool x11-utils x11-xserver-utils \
    && rm -rf /var/lib/apt/lists/*

COPY check-tools /usr/local/bin/check-tools
RUN chmod +x /usr/local/bin/check-tools \
    && git config --system safe.directory '*' \
    && git config --system init.defaultBranch main \
    && mkdir -p /workspace

WORKDIR /workspace
CMD ["sleep", "infinity"]
