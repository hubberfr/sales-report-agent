package org.example.salesreportagent.dataset.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dataset")
public class DatasetEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private String sourceType;
    private String sourceName;
    private String filePath;
    private String schemaJson;
    private Integer rowCount;
    private LocalDateTime createdAt;
}
