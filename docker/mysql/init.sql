-- ============================================================
-- DocTrace — MySQL 初始化脚本
-- docker-entrypoint-initdb.d 首次启动时自动执行（只读）
-- Hibernate 已配置 ddl-auto=update，所以只做：建库 + 授权 + 字符集
-- ============================================================

-- 字符集
ALTER DATABASE kb_system CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

-- 确保应用用户拥有完整权限（MYSQL_USER 在 docker-compose 里已创建，这里补授权）
-- 允许从任何内网容器访问
GRANT ALL PRIVILEGES ON kb_system.* TO 'doc_trace'@'%';
FLUSH PRIVILEGES;

-- 可选：演示数据 —— 首次部署时可直接手动插入，或等 Spring Boot sample-data-enabled=true 自动生成
-- INSERT IGNORE INTO department (id, name) VALUES (1, '计算机学院'), (2, '软件工程系');
-- INSERT IGNORE INTO user (login_id, password_hash, role, name, department_id)
--   VALUES ('admin', 'xxx', 'ADMIN', '系统管理员', 1), ('1001', 'xxx', 'STUDENT', '张同学', 1);
