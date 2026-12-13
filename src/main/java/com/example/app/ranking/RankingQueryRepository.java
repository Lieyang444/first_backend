package com.example.app.ranking;

import java.time.LocalDate;
import java.util.List;

/**
 * add-homepage-data-aggregation（D-2）：自然榜候选读端口。today 由服务经 Clock+zone 推导传入，
 * views_7d 的窗口过滤与多 guide 求和归 SQL（口径在 H2 集成测试锁）。
 */
public interface RankingQueryRepository {

    record SpotRow(long spotId, String title, String coverUrl, long views7d) {}

    record PostRow(long postId, String title, long replyCount, java.time.Instant publishedAt) {}

    /** 全部 spot 的自然榜序：views_7d DESC，同分 spot_id ASC；零浏览实体也出（views_7d=0）。 */
    List<SpotRow> spotCandidates(LocalDate today);

    /** 帖子自然榜序：reply_count DESC，同分 post_id ASC。 */
    List<PostRow> postCandidates();
}
