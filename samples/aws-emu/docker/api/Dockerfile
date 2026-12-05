FROM gradle:jdk21-corretto

RUN mkdir -p /home/emulator && chown 1000 /home/emulator
USER 1000
ENV HOME=/home/emulator

ADD init.sh ${HOME}

ENTRYPOINT ["/bin/sh", "/home/emulator/init.sh"]

