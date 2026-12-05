FROM public.ecr.aws/amazonlinux/amazonlinux:2023

ADD https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/latest/aws-emulator-aarch64.rpm /tmp/aws-emulator.rpm
RUN rpm -i /tmp/aws-emulator.rpm && rm /tmp/aws-emulator.rpm
RUN dnf install -y awscli-2 less

ENV HOME=/home/emulator
ENV EMULATOR_BIND_ADDRESS=0.0.0.0

RUN mkdir -p /home/emulator \
    && chown -R 1000 /home/emulator

WORKDIR $HOME
USER 1000
ENTRYPOINT ["aws-emulator"]
ARG ["-p", "9297"]
#ENTRYPOINT ["sleep", "infinity"]
