package org.example.salesreportagent.report.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface ReportMapper extends BaseMapper<ReportEntity> {
    default ReportEntity find(long sessionId, int version) {
        return selectOne(Wrappers.<ReportEntity>lambdaQuery()
                .eq(ReportEntity::getSessionId, sessionId)
                .eq(ReportEntity::getVersion, version)
                .eq(ReportEntity::getVerifyStatus, true));
    }

    default List<ReportEntity> listVersions(long sessionId) {
        return selectList(Wrappers.<ReportEntity>lambdaQuery()
                .select(ReportEntity::getVersion, ReportEntity::getTemplateType, ReportEntity::getCreatedAt)
                .eq(ReportEntity::getSessionId, sessionId)
                .eq(ReportEntity::getVerifyStatus, true)
                .orderByDesc(ReportEntity::getVersion));
    }
}
