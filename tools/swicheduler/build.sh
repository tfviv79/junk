#!/bin/sh
CUR_DIR=$(cd $(dirname $0); pwd)
cd $CUR_DIR;
OUT_DIR=out
SRCLIST=${OUT_DIR}/sourcefiles.lst
CLS_DIR=${OUT_DIR}/classes/

set -e

if [ ! -d "${OUT_DIR}" ]; then
    mkdir -p ${OUT_DIR}/classes
fi

find src/ -type f -name "*.java" > ${SRCLIST}


javac -encoding UTF-8 -d ${CLS_DIR} @${SRCLIST}
jar cfm ${OUT_DIR}/swicheduler.jar manifest.txt -C ${CLS_DIR} .
echo "built: swicheduler.jar"
