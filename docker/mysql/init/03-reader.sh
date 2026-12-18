#!/bin/sh
# 在 MySQL 首次初始化时使用本地 socket。密码仅经标准输入传给数据库。
(
  set -eu
  password=$(printf '%s' "$DB_READER_PASSWORD" | sed "s/'/''/g")
  MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -u root <<SQL
SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES';
CREATE USER 'report_reader'@'%' IDENTIFIED BY '$password';
GRANT SELECT ON sales_report.v_sales_order TO 'report_reader'@'%';
SQL
)
