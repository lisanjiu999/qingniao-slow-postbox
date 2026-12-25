package com.qingniao.mapper;

import com.qingniao.entity.CrisisCase;
import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

@Mapper
public interface CrisisCaseMapper {
    @Select("SELECT * FROM crisis_case WHERE id = #{id}")
    CrisisCase findById(Long id);

    @Select("SELECT * FROM crisis_case WHERE letter_id = #{letterId} AND status != 'RESOLVED' ORDER BY id DESC LIMIT 1")
    CrisisCase findActiveByLetterId(Long letterId);

    @Insert("INSERT INTO crisis_case(letter_id, student_id, risk_level, status, sop_progress, triggered_at) " +
            "VALUES(#{letterId}, #{studentId}, #{riskLevel}, #{status}, #{sopProgress}, NOW())")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(CrisisCase c);

    @Update("UPDATE crisis_case SET status = #{status}, supervisor_id = #{supervisorId}, sop_progress = #{sopProgress}, " +
            "identity_revealed = #{identityRevealed}, ack_at = #{ackAt}, resolved_at = #{resolvedAt}, notes = #{notes} WHERE id = #{id}")
    void update(CrisisCase c);

    @Select("SELECT c.id, c.status, c.risk_level AS riskLevel, c.triggered_at AS triggeredAt, c.ack_at AS ackAt, " +
            "c.resolved_at AS resolvedAt, c.sop_progress AS sopProgress, c.identity_revealed AS identityRevealed, c.notes, " +
            "c.letter_id AS letterId, s.nickname, s.anonymous_code AS anonymousCode, sc.name AS schoolName, " +
            "l.content_masked AS letterContent, l.image_path AS imagePath, l.risk_evidence AS riskEvidence, " +
            "(SELECT COUNT(*) FROM crisis_audit_log a WHERE a.case_id = c.id AND a.action = 'REVEAL') AS revealCount " +
            "FROM crisis_case c JOIN student s ON c.student_id = s.id JOIN letter l ON c.letter_id = l.id " +
            "JOIN school sc ON s.school_id = sc.id " +
            "ORDER BY FIELD(c.status,'OPEN','ACK','RESOLVED'), c.triggered_at DESC")
    List<Map<String, Object>> findAllDetailed();

    @Insert("INSERT INTO crisis_audit_log(case_id, supervisor_id, action, detail, created_at) " +
            "VALUES(#{caseId}, #{supervisorId}, #{action}, #{detail}, NOW())")
    void insertAudit(@Param("caseId") Long caseId, @Param("supervisorId") Long supervisorId,
                     @Param("action") String action, @Param("detail") String detail);
}