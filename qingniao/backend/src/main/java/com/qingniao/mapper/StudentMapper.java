package com.qingniao.mapper;

import com.qingniao.entity.Student;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface StudentMapper {
    @Select("SELECT * FROM student WHERE id = #{id}")
    Student findById(Long id);

    @Select("SELECT * FROM student WHERE anonymous_code = #{code}")
    Student findByCode(String code);

    @Select("SELECT * FROM student WHERE school_id = #{schoolId}")
    List<Student> findBySchool(Long schoolId);

    @Insert("INSERT INTO student(anonymous_code, nickname, school_id, grade_band, local_name) " +
            "VALUES(#{anonymousCode}, #{nickname}, #{schoolId}, #{gradeBand}, #{localName})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(Student student);
}