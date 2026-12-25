package com.qingniao.mapper;

import com.qingniao.entity.Reply;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface ReplyMapper {
    @Select("SELECT * FROM reply WHERE id = #{id}")
    Reply findById(Long id);

    @Select("SELECT * FROM reply WHERE letter_id = #{letterId} ORDER BY created_at DESC LIMIT 1")
    Reply findByLetter(Long letterId);

    @Select("SELECT * FROM reply WHERE volunteer_id = #{volunteerId} ORDER BY created_at")
    List<Reply> findByVolunteer(Long volunteerId);

    @Insert("INSERT INTO reply(letter_id, volunteer_id, content, image_path, ai_annotations, score, revision_count, created_at) " +
            "VALUES(#{letterId}, #{volunteerId}, #{content}, #{imagePath}, #{aiAnnotations}, #{score}, #{revisionCount}, NOW())")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(Reply reply);

    @Update("UPDATE reply SET supervisor_comment = #{comment} WHERE id = #{id}")
    void comment(@Param("id") Long id, @Param("comment") String comment);

    @Select("SELECT r.id, r.content, r.image_path AS replyImagePath, l.image_path AS imagePath, r.score, r.ai_annotations AS aiAnnotations, r.supervisor_comment AS supervisorComment, " +
            "r.created_at AS createdAt, l.risk_level AS riskLevel, l.content_masked AS letterContent, " +
            "s.nickname, s.anonymous_code AS anonymousCode, u.display_name AS volunteerName " +
            "FROM reply r JOIN letter l ON r.letter_id = l.id JOIN student s ON l.student_id = s.id " +
            "JOIN app_user u ON r.volunteer_id = u.id " +
            "WHERE l.risk_level = 'YELLOW' OR r.score < 85 OR r.image_path IS NOT NULL OR l.image_path IS NOT NULL " +
            "ORDER BY r.score ASC LIMIT 30")
    List<Map<String, Object>> findSampling();

    @Select("SELECT COUNT(*) FROM reply")
    int countAll();

    @Select("SELECT IFNULL(AVG(score), 0) FROM reply")
    double avgScore();

    @Select("SELECT COUNT(*) FROM reply WHERE revision_count = 0")
    int countOnePass();
}