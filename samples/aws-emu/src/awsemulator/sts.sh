#!/bin/sh
CUR_DIR=$(cd $(dirname $0); pwd)

if [ "$1" == "h" ]; then
  echo "$0 [1]"
  echo "  1: sts get-caller-identity"
  exit 1
elif [ "$1" == "1" ]; then
  $CUR_DIR/aws.sh sts get-caller-identity
else
  $CUR_DIR/aws.sh "$@"
fi
