package org.example.salesreportagent.dataset.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DatasetMapper extends BaseMapper<DatasetEntity> {
    default DatasetEntity findBySession(long sessionId) {
        return selectOne(Wrappers.<DatasetEntity>lambdaQuery()
                .eq(DatasetEntity::getSessionId, sessionId));
    }
}
