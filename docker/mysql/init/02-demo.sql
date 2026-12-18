SET NAMES utf8mb4;
USE sales_report;

CREATE TABLE demo_order (
    order_id VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    order_date DATE NOT NULL,
    region VARCHAR(64),
    category VARCHAR(100),
    channel VARCHAR(64),
    amount DECIMAL(18,2) NOT NULL,
    status ENUM('paid', 'shipped', 'refunded', 'cancelled') NOT NULL,
    PRIMARY KEY (order_id),
    KEY idx_order_period (order_date, status),
    KEY idx_order_channel (channel, order_date, status),
    CONSTRAINT ck_order_amount CHECK (amount >= 0)
) ENGINE=InnoDB COMMENT='仅用于课程演示的虚构订单，一行一单，金额单位为元';

LOAD DATA INFILE '/var/lib/mysql-files/orders.csv'
INTO TABLE demo_order CHARACTER SET utf8mb4
FIELDS TERMINATED BY ',' OPTIONALLY ENCLOSED BY '"'
LINES TERMINATED BY '\n' IGNORE 1 LINES
(order_id, order_date, region, category, channel, amount, @order_state)
SET status = TRIM(TRAILING '\r' FROM @order_state);

CREATE SQL SECURITY DEFINER VIEW v_sales_order AS
SELECT order_id, order_date, region, category, channel, amount, status
FROM demo_order;

-- 官方镜像默认给应用账号库级权限，初始化完成后只保留业务所需权限。
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'report_app'@'%';
GRANT SELECT, INSERT, UPDATE ON sales_report.report_session TO 'report_app'@'%';
GRANT SELECT, INSERT ON sales_report.dataset TO 'report_app'@'%';
GRANT SELECT, INSERT ON sales_report.chat_message TO 'report_app'@'%';
GRANT SELECT, INSERT ON sales_report.report TO 'report_app'@'%';
