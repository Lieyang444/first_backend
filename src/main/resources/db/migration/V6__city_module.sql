-- add-city-module：城市域建表。cities 是「城市归属」的唯一真值——未来景点域
-- attractions.city_id 引用本表 id（跨域不建库级外键，database-conventions §3），
-- slug 为公开定位符（uk_cities_slug 唯一索引是唯一真防线）。
--
-- 双引擎纪律（沿用 V1..V5 头注）：索引写独立语句、省略 ENGINE/CHARSET、不用 TIMESTAMP、
-- 不加 CHECK（合法域写列尾注释、校验在应用层，V2 status 列同构）。
--
-- 三个 *_json 列用 TEXT 存 JSON 字符串而非 MySQL JSON 列类型：H2 MODE=MySQL 对 JSON 列
-- 零先例，而 TEXT 可复用 V3 实测过的表达式默认值 DEFAULT ('') 一族写法绕开 MySQL 1101
-- （TEXT 列不能给字面量默认值）——「只展示不筛选的结构用 TEXT 存 JSON、应用层序列化」是
-- research_report_wanderchina_attractions.md §1.4 的在册裁决。
--
-- updated_at 刻意不写 ON UPDATE CURRENT_TIMESTAMP(3)：写路径不依赖该子句（两库行为不保证
-- 一致），日后写侧每个 UPDATE 的 SET 清单显式带 updated_at = ?（V3:49-51 同口径）。
-- 本单元读侧交付，写侧（管理端 CRUD）另立变更，数据暂由 SQL 维护（与 V1 占位表同现状）。

CREATE TABLE cities (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  -- 基础信息
  slug           VARCHAR(80)  NOT NULL,               -- 公开定位符，唯一性见 uk_cities_slug
  name           VARCHAR(80)  NOT NULL,               -- 中文本名
  name_en        VARCHAR(80),                         -- 英文名，可空
  category       VARCHAR(40)  NOT NULL,               -- 'historic'|'modern'|'nature'|'coastal'|'food'|'frontier'；无 CHECK，应用层守
  summary        VARCHAR(280),                        -- 列表卡片一句话（对齐 attractions.summary 宽度）
  -- 地理位置
  province       VARCHAR(60),                         -- 省级行政区名
  latitude       DECIMAL(9,6),                        -- 小数 6 位≈0.11 米，两库通用档位
  longitude      DECIMAL(9,6),
  timezone       VARCHAR(64),                         -- IANA 标识（Asia/Shanghai）
  -- 文化描述
  description    TEXT,                                -- 长文文化描述
  highlights_json TEXT         NOT NULL DEFAULT ('[]'),  -- JSON 字符串数组：城市亮点
  -- 媒体资源
  cover_url      VARCHAR(512),                        -- 对齐 spot.cover_url 宽度
  gallery_json   TEXT         NOT NULL DEFAULT ('[]'),  -- JSON 字符串数组：图集 URL
  video_url      VARCHAR(512),
  -- 实用信息
  best_season    VARCHAR(80),                         -- 最佳季节
  transport_note VARCHAR(240),                        -- 交通要点（机场/高铁）
  tips_json      TEXT         NOT NULL DEFAULT ('[]'),  -- JSON 字符串数组：实用贴士
  -- 公共两列
  created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE UNIQUE INDEX uk_cities_slug ON cities (slug);

-- 列表读路径是「WHERE category = ? ORDER BY slug」：二级索引按 (category, slug) 建，
-- 过滤等值命中且排序直接从索引有序读出；slug 显式写进第二列而非赌 InnoDB 隐式追加主键
-- （H2 不保证同构，V5 头注的显式列序裁决同口径）。
CREATE INDEX idx_cities_category ON cities (category, slug);
