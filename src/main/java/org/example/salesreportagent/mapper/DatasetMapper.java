package org.example.salesreportagent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;
import org.example.salesreportagent.entity.DatasetEntity;

@Mapper
public interface DatasetMapper extends BaseMapper<DatasetEntity> {
    default DatasetEntity findBySession(long sessionId) {
        return selectOne(Wrappers.<DatasetEntity>lambdaQuery()
                .eq(DatasetEntity::getSessionId, sessionId));
    }
}
