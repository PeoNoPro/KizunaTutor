package com.kizuna.features.learning_support.repository;

import com.kizuna.features.learning_support.entity.KanjiDictionary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface KanjiDictionaryRepository extends JpaRepository<KanjiDictionary, UUID> {

    Optional<KanjiDictionary> findByKanjiCharacter(String kanjiCharacter);

    @Query(value = "SELECT * FROM kanji_dictionary k WHERE " +
           "k.kanji_character = :kanjiChar AND " +
           "(:jlpt IS NULL OR :jlpt = '' OR :jlpt = 'ALL' OR UPPER(CAST(k.jlpt_level AS text)) = UPPER(:jlpt)) AND " +
           "(:strokeCount IS NULL OR k.stroke_count = :strokeCount) AND " +
           "(:minStroke IS NULL OR k.stroke_count >= :minStroke) AND " +
           "(:maxStroke IS NULL OR k.stroke_count <= :maxStroke)",
           countQuery = "SELECT count(*) FROM kanji_dictionary k WHERE " +
           "k.kanji_character = :kanjiChar AND " +
           "(:jlpt IS NULL OR :jlpt = '' OR :jlpt = 'ALL' OR UPPER(CAST(k.jlpt_level AS text)) = UPPER(:jlpt)) AND " +
           "(:strokeCount IS NULL OR k.stroke_count = :strokeCount) AND " +
           "(:minStroke IS NULL OR k.stroke_count >= :minStroke) AND " +
           "(:maxStroke IS NULL OR k.stroke_count <= :maxStroke)",
           nativeQuery = true)
    Page<KanjiDictionary> searchByExactCharacter(
            @Param("kanjiChar") String kanjiChar,
            @Param("jlpt") String jlpt,
            @Param("strokeCount") Short strokeCount,
            @Param("minStroke") Short minStroke,
            @Param("maxStroke") Short maxStroke,
            Pageable pageable
    );

    @Query(value = "SELECT * FROM kanji_dictionary k WHERE " +
           "(:jlpt IS NULL OR :jlpt = '' OR :jlpt = 'ALL' OR UPPER(CAST(k.jlpt_level AS text)) = UPPER(:jlpt)) AND " +
           "(:strokeCount IS NULL OR k.stroke_count = :strokeCount) AND " +
           "(:minStroke IS NULL OR k.stroke_count >= :minStroke) AND " +
           "(:maxStroke IS NULL OR k.stroke_count <= :maxStroke) AND " +
           "(:keyword IS NULL OR :keyword = '' OR " +
           " k.kanji_character = :keyword OR " +
           " k.han_viet ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.meaning ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.onyomi ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.kunyomi ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.radical = :keyword OR " +
           " k.unicode_hex = :keyword) AND " +
           "(:radPrimary = '' OR " +
           " k.radical = :radPrimary OR " +
           " (:radAlt <> '' AND k.radical = :radAlt) OR " +
           " k.svg_data LIKE :elemPattern1 OR " +
           " (:origPattern1 <> '' AND k.svg_data LIKE :origPattern1) OR " +
           " (:elemPattern2 <> '' AND k.svg_data LIKE :elemPattern2) OR " +
           " (:origPattern2 <> '' AND k.svg_data LIKE :origPattern2)) " +
           "ORDER BY " +
           "(CASE WHEN k.kanji_character = :keyword THEN 0 WHEN k.han_viet ILIKE :keyword THEN 1 ELSE 2 END), " +
           "(CASE WHEN :radPrimary <> '' AND (k.radical = :radPrimary OR (:radAlt <> '' AND k.radical = :radAlt)) THEN 0 ELSE 1 END), " +
           "k.stroke_count ASC, k.unicode_hex ASC",
           countQuery = "SELECT count(*) FROM kanji_dictionary k WHERE " +
           "(:jlpt IS NULL OR :jlpt = '' OR :jlpt = 'ALL' OR UPPER(CAST(k.jlpt_level AS text)) = UPPER(:jlpt)) AND " +
           "(:strokeCount IS NULL OR k.stroke_count = :strokeCount) AND " +
           "(:minStroke IS NULL OR k.stroke_count >= :minStroke) AND " +
           "(:maxStroke IS NULL OR k.stroke_count <= :maxStroke) AND " +
           "(:keyword IS NULL OR :keyword = '' OR " +
           " k.kanji_character = :keyword OR " +
           " k.han_viet ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.meaning ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.onyomi ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.kunyomi ILIKE CONCAT('%', :keyword, '%') OR " +
           " k.radical = :keyword OR " +
           " k.unicode_hex = :keyword) AND " +
           "(:radPrimary = '' OR " +
           " k.radical = :radPrimary OR " +
           " (:radAlt <> '' AND k.radical = :radAlt) OR " +
           " k.svg_data LIKE :elemPattern1 OR " +
           " (:origPattern1 <> '' AND k.svg_data LIKE :origPattern1) OR " +
           " (:elemPattern2 <> '' AND k.svg_data LIKE :elemPattern2) OR " +
           " (:origPattern2 <> '' AND k.svg_data LIKE :origPattern2))",
           nativeQuery = true)
    Page<KanjiDictionary> searchKanjiWithFilters(
            @Param("keyword") String keyword,
            @Param("radPrimary") String radPrimary,
            @Param("radAlt") String radAlt,
            @Param("elemPattern1") String elemPattern1,
            @Param("origPattern1") String origPattern1,
            @Param("elemPattern2") String elemPattern2,
            @Param("origPattern2") String origPattern2,
            @Param("jlpt") String jlpt,
            @Param("strokeCount") Short strokeCount,
            @Param("minStroke") Short minStroke,
            @Param("maxStroke") Short maxStroke,
            Pageable pageable
    );
    @Query(value = "SELECT * FROM kanji_dictionary k WHERE " +
           "(:jlpt IS NULL OR :jlpt = '' OR :jlpt = 'ALL' OR UPPER(CAST(k.jlpt_level AS text)) = UPPER(:jlpt)) AND " +
           "(k.kunyomi IS NOT NULL OR k.onyomi IS NOT NULL) " +
           "ORDER BY RANDOM() LIMIT :limit",
           nativeQuery = true)
    java.util.List<KanjiDictionary> findRandomPlayableKanji(@Param("jlpt") String jlpt, @Param("limit") int limit);
}
