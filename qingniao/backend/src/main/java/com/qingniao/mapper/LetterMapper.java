package com.qingniao.mapper;

import com.qingniao.entity.Letter;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface LetterMapper {
    @Select("SELECT * FROM letter WHERE id = #{id}")
    Letter findById(Long id);

    @Select("SELECT * FROM letter WHERE student_id = #{studentId} ORDER BY created_at")
    List<Letter> findByStudent(Long studentId);

    @Insert("INSERT INTO letter(student_id, school_id, content_raw, content_masked, image_path, risk_level, risk_score, " +
            "risk_evidence, status, senior_only, created_at) VALUES(#{studentId}, #{schoolId}, #{contentRaw}, #{contentMasked}, " +
            "#{imagePath}, #{riskLevel}, #{riskScore}, #{riskEvidence}, #{status}, #{seniorOnly}, NOW())")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(Letter letter);

    @Update("UPDATE letter SET status = #{status}, assigned_volunteer_id = #{assignedVolunteerId}, " +
            "senior_only = #{seniorOnly}, replied_at = #{repliedAt} WHERE id = #{id}")
    void updateFlow(Letter letter);

    /** 乐观状态锁：仅当信件仍在 POOL 且志愿者等级足够时认领成功，防并发重复领信 */
    @Update("UPDATE letter SET status = 'ASSIGNED', assigned_volunteer_id = #{volunteerId} " +
            "WHERE id = #{id} AND status = 'POOL' AND (#{senior} = 1 OR senior_only = 0)")
    int claimAtomic(@Param("id") Long id, @Param("volunteerId") Long volunteerId, @Param("senior") boolean senior);

    /** 乐观状态锁：仅当信件处于 ASSIGNED 且属于当前志愿者时置为 DELIVERED，防重复回信 */
    @Update("UPDATE letter SET status = 'DELIVERED', replied_at = NOW() " +
            "WHERE id = #{id} AND status = 'ASSIGNED' AND assigned_volunteer_id = #{volunteerId}")
    int deliverAtomic(@Param("id") Long id, @Param("volunteerId") Long volunteerId);

    /** 人工调整天气与路由（乐观状态锁：仅当状态未变时更新，防并发覆盖） */
    @Update("UPDATE letter SET risk_level = #{riskLevel}, risk_score = #{riskScore}, risk_evidence = #{riskEvidence}, " +
            "status = #{status}, senior_only = #{seniorOnly}, assigned_volunteer_id = NULL, replied_at = NULL " +
            "WHERE id = #{id} AND status = #{oldStatus}")
    int updateRiskAndRoute(@Param("id") Long id, @Param("riskLevel") String riskLevel, @Param("riskScore") int riskScore,
                           @Param("riskEvidence") String riskEvidence, @Param("status") String status,
                           @Param("seniorOnly") int seniorOnly, @Param("oldStatus") String oldStatus);

    @Select("SELECT l.id, l.status, l.risk_level AS riskLevel, l.risk_score AS riskScore, l.senior_only AS seniorOnly, " +
            "l.content_masked AS contentMasked, l.image_path AS imagePath, l.created_at AS createdAt, l.assigned_volunteer_id AS assignedVolunteerId, " +
            "s.nickname, s.anonymous_code AS anonymousCode, sc.name AS schoolName " +
            "FROM letter l JOIN student s ON l.student_id = s.id JOIN school sc ON l.school_id = sc.id " +
            "WHERE l.status = 'POOL' ORDER BY l.risk_score DESC, l.created_at")
    List<Map<String, Object>> findPool();

    @Select("SELECT l.id, l.status, l.risk_level AS riskLevel, l.risk_score AS riskScore, l.content_masked AS contentMasked, " +
            "l.image_path AS imagePath, l.risk_evidence AS riskEvidence, l.created_at AS createdAt, l.replied_at AS repliedAt, " +
            "s.nickname, s.anonymous_code AS anonymousCode " +
            "FROM letter l JOIN student s ON l.student_id = s.id WHERE l.school_id = #{schoolId} ORDER BY l.created_at DESC")
    List<Map<String, Object>> findBySchool(Long schoolId);

    @Select("SELECT l.id, l.status, l.risk_level AS riskLevel, l.content_masked AS contentMasked, l.created_at AS createdAt, " +
            "s.nickname, s.anonymous_code AS anonymousCode, sc.name AS schoolName " +
            "FROM letter l JOIN student s ON l.student_id = s.id JOIN school sc ON l.school_id = sc.id " +
            "WHERE l.status IN ('POOL','WAIT_REVIEW') ORDER BY l.created_at DESC LIMIT 30")
    List<Map<String, Object>> findReviewable();

    @Select("SELECT l.id, l.status, l.risk_level AS riskLevel, l.content_masked AS contentMasked, l.image_path AS imagePath, l.created_at AS createdAt, " +
            "s.nickname, s.anonymous_code AS anonymousCode, sc.name AS schoolName " +
            "FROM letter l JOIN student s ON l.student_id = s.id JOIN school sc ON l.school_id = sc.id " +
            "WHERE l.status = 'WAIT_REVIEW' ORDER BY l.created_at")
    List<Map<String, Object>> findWaitReview();

    @Select("SELECT l.id, l.status, l.risk_level AS riskLevel, l.content_masked AS contentMasked, l.image_path AS imagePath, l.created_at AS createdAt, " +
            "s.nickname, s.anonymous_code AS anonymousCode FROM letter l JOIN student s ON l.student_id = s.id " +
            "WHERE l.assigned_volunteer_id = #{volunteerId} AND l.status = 'ASSIGNED' ORDER BY l.created_at")
    List<Map<String, Object>> findMyAssigned(Long volunteerId);

    /** 时效看板：全部信件的等级、状态与起止时间（不回传正文，避免敏感内容外泄） */
    @Select("SELECT l.id, l.status, l.risk_level AS riskLevel, l.created_at AS createdAt, l.replied_at AS repliedAt, " +
            "s.nickname, s.anonymous_code AS anonymousCode, sc.name AS schoolName " +
            "FROM letter l JOIN student s ON l.student_id = s.id JOIN school sc ON l.school_id = sc.id " +
            "ORDER BY l.created_at DESC")
    List<Map<String, Object>> findForSla();

    @Select("SELECT COUNT(*) FROM letter WHERE status IN ('DELIVERED','CLOSED')")
    int countRepliedLetters();

    @Select("SELECT risk_level AS riskLevel, COUNT(*) AS cnt FROM letter GROUP BY risk_level")
    List<Map<String, Object>> countByLevel();

    @Select("SELECT status, COUNT(*) AS cnt FROM letter GROUP BY status")
    List<Map<String, Object>> countByStatus();
}
