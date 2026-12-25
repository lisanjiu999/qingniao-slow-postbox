-- 青鸟慢递 数据库结构（MySQL 8.0）
CREATE DATABASE IF NOT EXISTS qingniao DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE qingniao;

DROP TABLE IF EXISTS letter_feedback;
DROP TABLE IF EXISTS practice_log;
DROP TABLE IF EXISTS crisis_audit_log;
DROP TABLE IF EXISTS crisis_case;
DROP TABLE IF EXISTS reply;
DROP TABLE IF EXISTS memory_card;
DROP TABLE IF EXISTS letter;
DROP TABLE IF EXISTS student;
DROP TABLE IF EXISTS app_user;
DROP TABLE IF EXISTS school;

CREATE TABLE school (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(100) NOT NULL,
  region VARCHAR(100),
  boarding TINYINT DEFAULT 1 COMMENT '是否寄宿制'
) COMMENT='合作县域学校';

CREATE TABLE app_user (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username VARCHAR(50) NOT NULL UNIQUE,
  password_sha256 VARCHAR(64) NOT NULL,
  role VARCHAR(20) NOT NULL COMMENT 'SCHOOL/VOLUNTEER/SUPERVISOR',
  display_name VARCHAR(50) NOT NULL,
  school_id BIGINT NULL COMMENT '校园端用户所属学校',
  team_name VARCHAR(50) DEFAULT '青鸟3号邮局' COMMENT '志愿者接力小组',
  letters_replied INT DEFAULT 0,
  badges VARCHAR(500) DEFAULT '[]' COMMENT 'JSON 数组：能力勋章',
  cert_no VARCHAR(50) NULL COMMENT '督导师执业证书编号',
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='平台用户（三类角色）';

CREATE TABLE student (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  anonymous_code VARCHAR(20) NOT NULL UNIQUE COMMENT '匿名编号，如 QN-2026-0418',
  nickname VARCHAR(30) NOT NULL COMMENT '学生自选代号，如 小刺猬',
  school_id BIGINT NOT NULL,
  grade_band VARCHAR(20) COMMENT '学段：初中/小学',
  local_name VARCHAR(30) COMMENT '真实姓名——仅校方本地可见，云端接口对志愿者/督导默认脱敏',
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='匿名化学生档案';

CREATE TABLE letter (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL,
  school_id BIGINT NOT NULL,
  content_raw TEXT NOT NULL COMMENT '原始信件（仅校方与督导危机通道可见）',
  content_masked TEXT NOT NULL COMMENT 'PII 脱敏后信件（志愿者可见）',
  image_path VARCHAR(200) COMMENT '明信片照片路径',
  risk_level VARCHAR(10) NOT NULL DEFAULT 'GREEN' COMMENT 'GREEN/YELLOW/ORANGE/RED',
  risk_score INT DEFAULT 0,
  risk_evidence TEXT COMMENT 'JSON：证据句与命中规则',
  status VARCHAR(20) NOT NULL COMMENT 'POOL/WAIT_REVIEW/CRISIS_HOLD/ASSIGNED/DELIVERED/CLOSED',
  senior_only TINYINT DEFAULT 0 COMMENT '黄灯：仅资深志愿者可领',
  assigned_volunteer_id BIGINT NULL,
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  replied_at DATETIME NULL
) COMMENT='来信';

CREATE TABLE reply (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  letter_id BIGINT NOT NULL,
  volunteer_id BIGINT NOT NULL,
  content TEXT NOT NULL,
  image_path VARCHAR(200) NULL COMMENT '回信附带照片/小画路径',
  ai_annotations TEXT COMMENT 'JSON：AI 督导批注',
  score INT COMMENT 'AI 督导评分',
  revision_count INT DEFAULT 0 COMMENT '提交前纠偏次数',
  supervisor_comment VARCHAR(500) NULL COMMENT '督导抽检批注',
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_reply_letter (letter_id)
) COMMENT='回信';

CREATE TABLE letter_feedback (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  letter_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  mood VARCHAR(10) NOT NULL COMMENT '心情贴纸：SUNNY 心里亮了一点 / CLOUDY 有一点暖 / RAINY 还是有点难过',
  note VARCHAR(200) NULL COMMENT '孩子或老师的一句话',
  created_by BIGINT NOT NULL COMMENT '记录人（校方老师）',
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_feedback_letter (letter_id)
) COMMENT='孩子读信后的心情贴纸反馈（成效闭环）';

CREATE TABLE memory_card (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT NOT NULL UNIQUE,
  weather VARCHAR(10) COMMENT '情绪气象：晴空/薄雾/阵雨/雷暴预警',
  summary_text TEXT COMMENT '脱敏前情交接卡文本',
  key_events TEXT COMMENT 'JSON 数组',
  protective_factors TEXT COMMENT 'JSON 数组：兴趣与支持人物',
  updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT='跨志愿者记忆交接棒';

CREATE TABLE crisis_case (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  letter_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  risk_level VARCHAR(10) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/ACK/RESOLVED',
  supervisor_id BIGINT NULL,
  sop_progress TEXT COMMENT 'JSON：SOP 清单勾选状态',
  identity_revealed TINYINT DEFAULT 0 COMMENT '是否已凭校方密钥解除匿名',
  triggered_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  ack_at DATETIME NULL,
  resolved_at DATETIME NULL,
  notes VARCHAR(1000)
) COMMENT='危机熔断个案';

CREATE TABLE practice_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  volunteer_id BIGINT NOT NULL,
  letter_id BIGINT NOT NULL,
  hours DECIMAL(4,1) NOT NULL,
  kind VARCHAR(30) COMMENT '回信实践/危机协同/培训',
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='高校实践学时账本（只增不改）';

CREATE TABLE crisis_audit_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  case_id BIGINT NOT NULL COMMENT '危机个案 ID',
  supervisor_id BIGINT NOT NULL COMMENT '操作督导师 ID',
  action VARCHAR(20) NOT NULL COMMENT 'ACK/REVEAL/RESOLVE/ESCALATE',
  detail VARCHAR(255) COMMENT '操作说明',
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  INDEX idx_case (case_id)
) COMMENT='危机个案敏感操作审计日志';