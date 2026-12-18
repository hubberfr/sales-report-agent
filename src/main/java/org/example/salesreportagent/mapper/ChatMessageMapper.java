package org.example.salesreportagent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.salesreportagent.entity.ChatMessageEntity;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessageEntity> {
}
