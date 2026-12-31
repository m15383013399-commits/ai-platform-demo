-- AI Platform · 知识库切片向量列（kb_chunk.embedding / embedding_model / embedding_dim 增量列）
-- 库：ai_platform（MySQL 8）；可重复执行（已存在列时跳过）

USE ai_platform;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_chunk' AND COLUMN_NAME = 'embedding');
SET @ddl := IF(@c = 0,
  'ALTER TABLE kb_chunk ADD COLUMN embedding LONGBLOB NULL COMMENT ''切片向量：float32 小端字节序，维度见 embedding_dim'' AFTER content',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_chunk' AND COLUMN_NAME = 'embedding_model');
SET @ddl := IF(@c = 0,
  'ALTER TABLE kb_chunk ADD COLUMN embedding_model VARCHAR(64) NULL COMMENT ''生成该向量的 embedding 模型名'' AFTER embedding',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_chunk' AND COLUMN_NAME = 'embedding_dim');
SET @ddl := IF(@c = 0,
  'ALTER TABLE kb_chunk ADD COLUMN embedding_dim INT NULL COMMENT ''向量维度'' AFTER embedding_model',
  'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
