package com.qingniao.mapper;

import com.qingniao.entity.MemoryCard;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MemoryCardMapper {
    @Select("SELECT * FROM memory_card WHERE student_id = #{studentId}")
    MemoryCard findByStudent(Long studentId);

    @Insert("INSERT INTO memory_card(student_id, weather, summary_text, key_events, protective_factors) " +
            "VALUES(#{studentId}, #{weather}, #{summaryText}, #{keyEvents}, #{protectiveFactors})")
    void insert(MemoryCard card);

    @Update("UPDATE memory_card SET weather = #{weather}, summary_text = #{summaryText}, " +
            "key_events = #{keyEvents}, protective_factors = #{protectiveFactors} WHERE student_id = #{studentId}")
    void update(MemoryCard card);
}