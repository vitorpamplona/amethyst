# geode for LNVPS's managed apps (https://github.com/LNVPS/api, `catalog/`): the released geode image
# with what that platform needs. README.md beside this file says why and how to publish the entry.
#
#   docker build -t geode-lnvps:local --build-arg GEODE=ghcr.io/vitorpamplona/geode:<version> geode/packaging/lnvps
#
# Published on every release by .github/workflows/create-release.yml (docker-geode job) as
# ghcr.io/vitorpamplona/geode:<version>-lnvps.
ARG GEODE=ghcr.io/vitorpamplona/geode:latest
FROM ${GEODE} AS geode

# The native libraries, taken out of their jars for this architecture. The JVM would unpack them into
# /tmp at every start, which LNVPS may mount noexec.
FROM --platform=$BUILDPLATFORM eclipse-temurin:25-jdk AS natives
ARG TARGETARCH
COPY --from=geode /opt/geode/lib /lib-jars
WORKDIR /unpacked
RUN set -eu; \
    case "$TARGETARCH" in \
      amd64) secp=linux-x86_64; sqlite=linux_x64 ;; \
      arm64) secp=linux-aarch64; sqlite=linux_arm64 ;; \
      *) echo "no native libraries for $TARGETARCH" >&2; exit 1 ;; \
    esac; \
    for jar in /lib-jars/secp256k1-kmp-jni-jvm-linux-*.jar /lib-jars/sqlite-bundled-jvm-*.jar; do jar xf "$jar"; done; \
    mkdir /native; \
    cp "fr/acinq/secp256k1/jni/native/$secp/libsecp256k1-jni.so" "natives/$sqlite/libsqliteJni.so" /native/

FROM geode
COPY --from=natives --chmod=0755 /native /opt/geode/native
# Half of the container's memory for the heap: the default quarter is too small for the first sync of
# the trust scores (geode/plans/2026-12-20-personal-relay.md, "Memory").
# JAVA_OPTS is the operator's to replace.
ENV JAVA_OPTS=-XX:MaxRAMPercentage=50
# Apart from JAVA_OPTS, so replacing that can't send the libraries back to /tmp.
ENV GEODE_OPTS="-Dfr.acinq.secp256k1.lib.path=/opt/geode/native -Dandroidx.sqlite.driver.bundled.path=/opt/geode/native"
# SQLite sorts on disk while it builds an index. On the data volume, not in /tmp, which is small there:
# a pod that fills it is evicted.
ENV SQLITE_TMPDIR=/var/lib/geode
# LNVPS mounts the config here and can't pass arguments. Without the file geode refuses to start,
# where the plain image would run an open relay in memory.
CMD ["--config", "/etc/geode/geode.toml"]
