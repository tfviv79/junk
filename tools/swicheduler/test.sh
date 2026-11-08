#!/bin/sh
CUR_DIR=$(cd $(dirname $0); pwd)
cd $CUR_DIR;
OUT_DIR=out
SRCLIST=${OUT_DIR}/sourcefiles-test.lst
CLS_DIR=${OUT_DIR}/classes-test/

set -e

if [ ! -d "${CLS_DIR}" ]; then
    mkdir -p ${CLS_DIR}
fi

find src/ test/ -type f -name "*.java" > ${SRCLIST}

javac -encoding UTF-8 -d ${CLS_DIR} @${SRCLIST}

java -cp ${CLS_DIR} app.AllTests
