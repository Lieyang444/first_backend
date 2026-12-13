-- add-homepage-data-aggregation（design D-1/D-7）：聚合两表（规格 §4 原文口径）+ 四张最小列占位域表。
-- 双向兼容写法（D-1 探针对象，H2 2.x MODE=MySQL 与 MySQL 8.0 均可执行）：
--   1) BOOLEAN 替代 TINYINT(1)——MySQL 中 BOOLEAN 即 signed TINYINT(1) 同义，布尔约定不变；
--   2) 规格内联 KEY 拆为独立 CREATE INDEX——两库等价，索引命名沿用 idx_ 规范；
--   3) 省略 ENGINE/CHARSET 子句——MySQL 8.0 默认即 InnoDB + utf8mb4，与项目 MySQL 规范一致且 H2 无此语法。
-- DATETIME(3)/DEFAULT CURRENT_TIMESTAMP(3)/ON UPDATE/AUTO_INCREMENT/复合主键为 H2 兼容性实测点。

CREATE TABLE page_view_stats (
  entity_type  VARCHAR(16)  NOT NULL,             -- 'guide'（当前仅此类型参与榜单）
  entity_id    BIGINT       NOT NULL,             -- 攻略 id
  stat_date    DATE         NOT NULL,             -- 聚合时区自然日（假设 A6）
  views        BIGINT       NOT NULL DEFAULT 0,   -- 当日浏览量
  updated_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (entity_type, entity_id, stat_date) -- 天然幂等键
);

CREATE TABLE recommend_slots (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  page        VARCHAR(32)  NOT NULL,              -- 'home'
  slot_key    VARCHAR(64)  NOT NULL,              -- 'home_top_spots' | 'home_hot_posts'
  item_type   VARCHAR(16)  NOT NULL,              -- 'spot' | 'post'
  item_id     BIGINT       NOT NULL,
  position    SMALLINT     NOT NULL,              -- 1..20（接口 limit 上限 20）
  start_at    DATETIME(3)  NOT NULL,
  end_at      DATETIME(3)  NOT NULL,              -- 校验 start_at < end_at
  enabled     BOOLEAN      NOT NULL DEFAULT TRUE, -- ≡ signed TINYINT(1)，见项目布尔约定
  updated_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
);

CREATE INDEX idx_recommend_slots_lookup ON recommend_slots (page, slot_key, enabled, start_at, end_at);

-- 占位域表（D-7）：规格称"平台既有"但 repo 零基础表，本单元只读占位以支撑 join/聚合/存在性校验；
-- 表所有权归未来内容/帖子域单元，届时以 MODIFIED 需求 + 增量迁移演化管理（ADR-0007 记录）。

CREATE TABLE spot (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  title        VARCHAR(120) NOT NULL,
  cover_url    VARCHAR(512),
  published_at DATETIME(3)  NOT NULL
);

CREATE TABLE guide (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  spot_id      BIGINT       NOT NULL,
  published_at DATETIME(3)  NOT NULL
);

CREATE INDEX idx_guide_spot ON guide (spot_id);

CREATE TABLE posts (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  title        VARCHAR(120) NOT NULL,
  reply_count  INT          NOT NULL DEFAULT 0,
  published_at DATETIME(3)  NOT NULL
);

CREATE TABLE page_view_events (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  entity_type VARCHAR(16)  NOT NULL,              -- 'guide'
  entity_id   BIGINT       NOT NULL,
  viewed_at   DATETIME(3)  NOT NULL
);

CREATE INDEX idx_page_view_events_window ON page_view_events (entity_type, entity_id, viewed_at);
