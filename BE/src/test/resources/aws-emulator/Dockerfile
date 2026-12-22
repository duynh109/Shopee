FROM public.ecr.aws/amazonlinux/amazonlinux:2023-minimal@sha256:25794959aab7b0b78fc72e6d4efc8231edb514e90b776be67dd693d2f7ecbd84

# Ghim hai gói AWS Emulator 1.0.1294 để CI và local dùng cùng bản.
RUN set -eu; \
    arch="$(uname -m)"; \
    case "$arch" in \
        x86_64) sha=639ab2f157189caa48de3580ea854ba5090ad04b8e08a1d7e56502299ee74d27 ;; \
        aarch64) sha=cf35296d6577df32d374ce0eaa54b0cc5589588d205ff6072456ecb7f72d886d ;; \
        *) echo "AWS Emulator test không hỗ trợ $arch" >&2; exit 1 ;; \
    esac; \
    curl -fsSL --retry 3 "https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/aws-emulator-1.0.1294-1-$arch.rpm" -o /tmp/aws-emulator.rpm; \
    echo "$sha  /tmp/aws-emulator.rpm" | sha256sum -c -; \
    rpm -i /tmp/aws-emulator.rpm; \
    rm /tmp/aws-emulator.rpm; \
    mkdir -p /home/emulator; \
    chown 1000 /home/emulator

USER 1000
ENV HOME=/home/emulator EMULATOR_BIND_ADDRESS=0.0.0.0
ENTRYPOINT ["aws-emulator"]
