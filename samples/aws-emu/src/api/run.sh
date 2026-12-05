# 既存のAWS認証情報が環境変数にある場合はクリア
unset AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY AWS_SESSION_TOKEN AWS_PROFILE

#export AWS_ENDPOINT_URL=https://127.0.0.1:9297
export AWS_ENDPOINT_URL="https://awsemulator:9297"
export AWS_SHARED_CREDENTIALS_FILE=$HOME/.aws/emulator/9297/emulator_credentials
export AWS_CONFIG_FILE=$HOME/.aws/emulator/9297/config
export AWS_EC2_METADATA_DISABLED=true
export AWS_DISABLE_HOST_PREFIX_INJECTION=true
export AWS_REGION=us-east-1

## Java SDK 2.x 用の証明書（PKCS12トラストストア）を指定
##export JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$HOME/.aws/emulator/9297/truststore.p12 -Djavax.net.ssl.trustStoreType=PKCS12"

## test 
# curl -k https://awsemulator:9297/__admin/health

gradle run
