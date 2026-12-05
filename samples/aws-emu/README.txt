docker compose build
docker compose up


docker compose exec awsemulator /bin/sh
  cd bin
  bash sts.sh 1


docker compose exec api /bin/sh
  cd api
  bash run.sh


困りポイント
　・httpsの証明書は自動で作られるが、Javaの場合、トラストストアをそれにしてしまうと他の機能で
　　通常のものが通らなくなる.
　   (証明書が127.0.0.1 向けしかないので、network_mode: "service:awsemulator" でNWを同一にするしかない)
　・SSL検証の無効化が、javaだと面倒くさくて、サービスごとのクライアントに差し込むしかない。
    面倒だが、Profileで切り替えるようにしかなさそう。
  ・ドメイン周りだと、s3がバケット指定すると、 バケット名.awsemulator みたいなホストとしてアクセスしようとするので、
    forcePathStyle を設定する必要がある。

　↓結果的には、ドメイン名よりかは、127.0.0.1 の方が良さそうに思ってしまうが・・・。
  一つ目の問題は、keytoolでjdkが持っているCAとマージすれば、良さそう。

あと。Javaのバージョンが古いのか、ドメイン名に _ が入るとパースがおかしくなるみたいで、
aws_emulator --> awsemulator に変えている。
