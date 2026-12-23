package org.example.salesreportagent.report.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("report")
public class ReportEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private Long datasetId;
    private Integer version;
    private String templateType;
    private String planJson;
    private String resultJson;
    private Boolean verifyStatus;
    private String filePath;
    private LocalDateTime createdAt;
}
