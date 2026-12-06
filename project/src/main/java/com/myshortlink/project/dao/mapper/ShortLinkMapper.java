package com.myshortlink.project.dao.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.myshortlink.project.dao.entity.ShortLink;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Mapper
public interface ShortLinkMapper extends BaseMapper<ShortLink> {
    @Select("""
            SELECT id, short_uri, origin_url, gid, created_type, valid_date_type, valid_date, description, created_at
            FROM short_link
            WHERE gid = #{gid}
            ORDER BY created_at DESC, id DESC
            LIMIT #{size} OFFSET #{offset}
            """)
    List<ShortLink> findPageByGid(@Param("gid") String gid, @Param("size") int size, @Param("offset") long offset);

    @Select("""
            SELECT id, short_uri
            FROM short_link
            WHERE id > #{lastId}
            ORDER BY id
            LIMIT #{size}
            """)
    List<ShortLink> findShortUrisAfter(@Param("lastId") long lastId, @Param("size") int size);

    default Map<String, Long> countByGids(List<String> gids) {
        if (gids.isEmpty()) {
            return Map.of();
        }
        List<Map<String, Object>> rows = selectMaps(Wrappers.<ShortLink>query()
                .select("LOWER(gid) AS gid", "COUNT(*) AS linkCount")
                .in("gid", gids)
                .groupBy("LOWER(gid)"));
        Map<String, Long> counts = new HashMap<>();
        for (Map<String, Object> row : rows) {
            counts.put((String) row.get("gid"), ((Number) row.get("linkCount")).longValue());
        }
        return counts;
    }

    default Optional<ShortLink> findByShortUri(String shortUri) {
        ShortLink shortLink = selectOne(Wrappers.lambdaQuery(ShortLink.class)
                .eq(ShortLink::getShortUri, shortUri));
        return Optional.ofNullable(shortLink);
    }
}
