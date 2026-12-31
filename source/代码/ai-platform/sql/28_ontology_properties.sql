-- 属性定义与所属的类型行一起冻结。旧对象没有定义时保留原实例 props_json。
USE ai_platform;
SET @ddl := IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ont_object_type' AND COLUMN_NAME = 'properties_json'),
    'DO 0', 'ALTER TABLE ont_object_type ADD COLUMN properties_json JSON NULL COMMENT ''属性定义'' AFTER description');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
