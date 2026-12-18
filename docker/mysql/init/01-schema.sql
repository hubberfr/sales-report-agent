SET NAMES utf8mb4;
USE sales_report;

CREATE TABLE report_session (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(160) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB COMMENT='报表会话';

CREATE TABLE chat_message (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    role ENUM('USER', 'ASSISTANT', 'TOOL') NOT NULL,
    content TEXT NOT NULL,
    tool_call_json JSON COMMENT '工具名、脱敏参数和调用结果摘要',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_chat_history (session_id, id),
    FOREIGN KEY (session_id) REFERENCES report_session(id)
) ENGINE=InnoDB COMMENT='聊天记录，按会话和消息 ID 顺序读取';

CREATE TABLE dataset (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL UNIQUE,
    source_type ENUM('CSV', 'XLSX', 'MYSQL') NOT NULL,
    source_name VARCHAR(255) NOT NULL COMMENT '原文件名或预置视图名',
    file_path VARCHAR(512) NOT NULL COMMENT '冻结订单快照的相对路径',
    schema_json JSON NOT NULL COMMENT '表头、类型、字段映射及单位',
    row_count INT NOT NULL CHECK (row_count BETWEEN 1 AND 10000),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_snapshot (session_id, id),
    FOREIGN KEY (session_id) REFERENCES report_session(id)
) ENGINE=InnoDB COMMENT='每个会话绑定一份数据快照';

CREATE TABLE report (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    dataset_id BIGINT NOT NULL,
    version INT NOT NULL CHECK (version > 0),
    template_type ENUM('WEEKLY', 'MONTHLY', 'ANALYSIS') NOT NULL,
    plan_json JSON NOT NULL COMMENT '已确认的期间、筛选条件、指标与图表方案',
    result_json JSON NOT NULL COMMENT '计算结果、单位及数字来源',
    verify_status BOOLEAN NOT NULL COMMENT '仅保存通过核验的报告' CHECK (verify_status = 1),
    file_path VARCHAR(512) NOT NULL COMMENT '报表文件的相对路径',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_report_version (session_id, version),
    -- 同时校验快照归属，防止一个会话引用另一会话的订单。
    FOREIGN KEY (session_id, dataset_id) REFERENCES dataset(session_id, id)
) ENGINE=InnoDB COMMENT='报表历史，同一会话按版本号递增';
