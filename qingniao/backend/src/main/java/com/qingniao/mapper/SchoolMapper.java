package com.qingniao.mapper;

import com.qingniao.entity.School;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SchoolMapper {
    @Select("SELECT * FROM school WHERE id = #{id}")
    School findById(Long id);

    @Select("SELECT * FROM school")
    List<School> findAll();
}