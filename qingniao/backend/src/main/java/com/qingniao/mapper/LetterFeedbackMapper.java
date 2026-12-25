package com.qingniao.mapper;

import com.qingniao.entity.LetterFeedback;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface LetterFeedbackMapper {

    @Select("SELECT * FROM letter_feedback WHERE letter_id = #{letterId}")
    LetterFeedback findByLetter(Long letterId);

    /** 一封信一条反馈：重复录入视为更新，保留最新心情与备注 */
    @Insert("INSERT INTO letter_feedback(letter_id, student_id, mood, note, created_by, created_at) " +
            "VALUES(#{letterId}, #{studentId}, #{mood}, #{note}, #{createdBy}, NOW()) " +
            "ON DUPLICATE KEY UPDATE mood = VALUES(mood), note = VALUES(note), " +
            "created_by = VALUES(created_by), created_at = NOW()")
    void upsert(LetterFeedback feedback);

    @Select("SELECT COUNT(*) FROM letter_feedback")
    int countAll();

    @Select("SELECT mood, COUNT(*) AS cnt FROM letter_feedback GROUP BY mood")
    List<Map<String, Object>> countByMood();

    @Select("SELECT f.id, f.letter_id AS letterId, f.mood, f.note, f.created_at AS createdAt, " +
            "s.nickname, s.anonymous_code AS anonymousCode, sc.name AS schoolName " +
            "FROM letter_feedback f JOIN student s ON f.student_id = s.id JOIN school sc ON s.school_id = sc.id " +
            "WHERE f.mood = #{mood} ORDER BY f.created_at DESC LIMIT 20")
    List<Map<String, Object>> findByMood(String mood);

    @Select("SELECT f.id, f.letter_id AS letterId, f.mood, f.note, f.created_at AS createdAt, " +
            "s.nickname, s.anonymous_code AS anonymousCode, sc.name AS schoolName " +
            "FROM letter_feedback f JOIN student s ON f.student_id = s.id JOIN school sc ON s.school_id = sc.id " +
            "ORDER BY f.created_at DESC LIMIT 12")
    List<Map<String, Object>> findRecent();
}
