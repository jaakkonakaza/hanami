FROM eclipse-temurin:21-jdk@sha256:da9d3a4f7650db39b918fc5a2c3da76556fb8cc8e5f3767cdea0bb409286951a

ARG TARGETARCH
ARG SCALA_CLI_VERSION=1.14.0
ARG SCALA_CLI_AMD64_SHA256=7a55547894ecbc9cbf8682c5b2eb3680df0a305dc490e80a491ab873601baaa7
ARG SCALA_CLI_ARM64_SHA256=cccd7f0226118c5ee84435d5760c58c12c08972f15f70c528592cb638d83c5ee

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl gzip ca-certificates python3 \
    && case "$TARGETARCH" in \
         amd64) scala_arch=x86_64; scala_sha256="$SCALA_CLI_AMD64_SHA256" ;; \
         arm64) scala_arch=aarch64; scala_sha256="$SCALA_CLI_ARM64_SHA256" ;; \
         *) echo "Unsupported architecture: $TARGETARCH" >&2; exit 1 ;; \
       esac \
    && curl --fail --location \
       "https://github.com/VirtusLab/scala-cli/releases/download/v${SCALA_CLI_VERSION}/scala-cli-${scala_arch}-pc-linux.gz" \
       -o /tmp/scala-cli.gz \
    && echo "$scala_sha256  /tmp/scala-cli.gz" | sha256sum --check --strict \
    && gzip -d /tmp/scala-cli.gz \
    && install -m 0755 /tmp/scala-cli /usr/local/bin/scala-cli \
    && rm -rf /var/lib/apt/lists/* /tmp/scala-cli
RUN printf 'object Preload:\n  def value = 1\n' > /tmp/Preload.scala \
    && scala-cli compile /tmp/Preload.scala --scala 3.3.8 --server=false --workspace /tmp/scala-preload \
    && rm -rf /tmp/Preload.scala /tmp/scala-preload

COPY gw /gw
RUN chmod 0755 /gw

ENTRYPOINT ["/gw"]
