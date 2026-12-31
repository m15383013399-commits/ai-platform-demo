-- AI Platform · 知识库源文件存储（MinIO 对象 key + SHA-256）
-- 库：ai_platform（MySQL 8）；可重复执行；后端 DataInitializer 也会幂等补列

USE ai_platform;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_document' AND COLUMN_NAME = 'storage_key');
SET @s := IF(@c = 0,
  'ALTER TABLE kb_document ADD COLUMN storage_key VARCHAR(255) NULL COMMENT ''MinIO 源文件对象 key；NULL 表示未保存源文件'' AFTER raw_text',
  'SELECT 1');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'kb_document' AND COLUMN_NAME = 'file_hash');
SET @s := IF(@c = 0,
  'ALTER TABLE kb_document ADD COLUMN file_hash CHAR(64) NULL COMMENT ''源文件 SHA-256（hex）'' AFTER storage_key',
  'SELECT 1');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
