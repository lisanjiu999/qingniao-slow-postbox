package com.qingniao.mapper;

import com.qingniao.entity.PracticeLog;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface PracticeLogMapper {
    @Insert("INSERT INTO practice_log(volunteer_id, letter_id, hours, kind, created_at) " +
            "VALUES(#{volunteerId}, #{letterId}, #{hours}, #{kind}, NOW())")
    void insert(PracticeLog log);

    @Select("SELECT * FROM practice_log WHERE volunteer_id = #{volunteerId} ORDER BY created_at DESC")
    List<PracticeLog> findByVolunteer(Long volunteerId);

    @Select("SELECT IFNULL(SUM(hours), 0) FROM practice_log WHERE volunteer_id = #{volunteerId}")
    double sumHours(Long volunteerId);

    @Select("SELECT IFNULL(SUM(hours), 0) FROM practice_log")
    double sumAllHours();
}