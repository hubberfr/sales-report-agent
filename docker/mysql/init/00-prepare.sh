#!/bin/sh
# MySQL 启动时会修改导入目录的属主。先将只读样本挂到目录外，再以 mysql 用户复制。
cp /orders.csv /var/lib/mysql-files/orders.csv
