#!/bin/sh
CUR_DIR=$(cd $(dirname $0); pwd)

MODE=$1

cd $CUR_DIR;
OUT_DIR=out
if [ ! -d "${OUT_DIR}" ]; then
    mkdir -p ${OUT_DIR}
fi


if [ "$MODE" == "build" ]; then
    SRCLIST=${OUT_DIR}/sourcefiles.lst
    CLS_DIR=${OUT_DIR}/classes/
    
    set -e
    
    if [ ! -d "${CLS_DIR}" ]; then
        mkdir -p ${CLS_DIR}
    fi
    
    find src/main/java -type f -name "*.java" > ${SRCLIST}
    
    
    javac -encoding UTF-8 -d ${CLS_DIR} @${SRCLIST}
    if [ -d src/main/resources ]; then
        cp -r src/main/resources/* ${CLS_DIR}
    fi
    jar cfm ${OUT_DIR}/swicheduler.jar manifest.txt -C ${CLS_DIR} .
    echo "built: swicheduler.jar"
elif [ "$MODE" == "run" ]; then
    java -jar out/swicheduler.jar
elif [ "$MODE" == "test" ]; then
    TESTSRCLIST=${OUT_DIR}/sourcefiles-test.lst
    TESTCLS_DIR=${OUT_DIR}/classes-test/
    
    set -e
    
    if [ ! -d "${TESTCLS_DIR}" ]; then
        mkdir -p ${TESTCLS_DIR}
    fi
    
    find src/main/java src/test/java -type f -name "*.java" > ${TESTSRCLIST}
    
    javac -encoding UTF-8 -d ${TESTCLS_DIR} @${TESTSRCLIST}
    
    java -cp ${TESTCLS_DIR} app.AllTests
else
    echo "build|run|test"
    exit 1
fi
