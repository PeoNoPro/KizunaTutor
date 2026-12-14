package com.kizuna.features.learning_support.service.impl;

import com.kizuna.features.learning_support.dto.KanjiCardDto;
import com.kizuna.features.learning_support.entity.KanjiDictionary;
import com.kizuna.features.learning_support.repository.KanjiDictionaryRepository;
import com.kizuna.features.learning_support.service.KanjiDictionaryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class KanjiDictionaryServiceImpl implements KanjiDictionaryService {

    private static final String SUOC_PRIMARY = "\u8FB6"; // 辶
    private static final String SUOC_ALT = "\u2ECC";     // ⻌
    private static final Set<String> VARIANT_ONLY_RADICALS = Set.of(
            "\u4EBB", // 亻
            "\u706C", // 灬
            "\u5FC4", // 忄
            "\u6C35", // 氵
            "\u8279", // 艹
            "\u624C"  // 扌
    );

    private final KanjiDictionaryRepository kanjiRepository;
    private final java.util.Map<String, String> svgFallbackCache = new java.util.concurrent.ConcurrentHashMap<>();

    private record RadicalCriteria(
            String primary,
            String alt,
            String elemPattern1,
            String origPattern1,
            String elemPattern2,
            String origPattern2
    ) {
        static final RadicalCriteria EMPTY = new RadicalCriteria("", "", "", "", "", "");
    }

    @Override
    @Transactional(readOnly = true)
    public Page<KanjiCardDto> searchKanji(String keyword, String radical, String jlpt, Short strokeCount, Short minStroke, Short maxStroke, Pageable pageable) {
        String jlptParam = (jlpt != null && !jlpt.isBlank() && !jlpt.equalsIgnoreCase("ALL")) ? jlpt.trim().toUpperCase() : null;
        String kwParam = (keyword != null && !keyword.isBlank()) ? keyword.trim() : null;
        String radParam = (radical != null && !radical.isBlank()) ? radical.trim() : null;

        if (radParam != null && !isValidRadicalChar(radParam)) {
            return Page.empty(pageable);
        }

        // Tối ưu hóa: Chỉ dùng exact-character shortcut khi KHÔNG lọc theo bộ thủ
        if (radParam == null && kwParam != null && kwParam.length() == 1 && kwParam.matches("[\\u4E00-\\u9FAF]")) {
            Page<KanjiDictionary> exactPage = kanjiRepository.searchByExactCharacter(kwParam, jlptParam, strokeCount, minStroke, maxStroke, pageable);
            if (exactPage.hasContent()) {
                return exactPage.map(this::toDto);
            }
        }

        RadicalCriteria criteria = resolveRadicalCriteria(radParam);
        Page<KanjiDictionary> paged = kanjiRepository.searchKanjiWithFilters(
                kwParam,
                criteria.primary(),
                criteria.alt(),
                criteria.elemPattern1(),
                criteria.origPattern1(),
                criteria.elemPattern2(),
                criteria.origPattern2(),
                jlptParam,
                strokeCount,
                minStroke,
                maxStroke,
                pageable
        );

        return paged.map(this::toDto);
    }

    private boolean isValidRadicalChar(String rad) {
        if (rad.codePointCount(0, rad.length()) != 1) {
            return false;
        }
        int cp = rad.codePointAt(0);
        return (cp >= 0x2E80 && cp <= 0x2FDF)   // CJK Radicals Supplement & Kangxi Radicals
                || (cp >= 0x3400 && cp <= 0x4DBF) // CJK Extension A
                || (cp >= 0x4E00 && cp <= 0x9FFF) // CJK Unified Ideographs
                || (cp >= 0xF900 && cp <= 0xFAFF) // CJK Compatibility Ideographs
                || (cp >= 0x20000 && cp <= 0x2FA1F);
    }

    private RadicalCriteria resolveRadicalCriteria(String radParam) {
        if (radParam == null) {
            return RadicalCriteria.EMPTY;
        }
        if (SUOC_PRIMARY.equals(radParam) || SUOC_ALT.equals(radParam)) {
            return new RadicalCriteria(
                    SUOC_PRIMARY,
                    SUOC_ALT,
                    "%kvg:element=\"" + SUOC_PRIMARY + "\"%",
                    "%kvg:original=\"" + SUOC_PRIMARY + "\"%",
                    "%kvg:element=\"" + SUOC_ALT + "\"%",
                    "%kvg:original=\"" + SUOC_ALT + "\"%"
            );
        }
        String elemPattern = "%kvg:element=\"" + radParam + "\"%";
        String origPattern = VARIANT_ONLY_RADICALS.contains(radParam)
                ? ""
                : "%kvg:original=\"" + radParam + "\"%";
        return new RadicalCriteria(radParam, "", elemPattern, origPattern, "", "");
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<KanjiDictionary> findByCharacter(String character) {
        if (character == null || character.isBlank()) return Optional.empty();
        return kanjiRepository.findByKanjiCharacter(character.trim().substring(0, 1))
                .map(this::hydrateSvgDataIfMissing);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<KanjiDictionary> findById(UUID id) {
        return kanjiRepository.findById(id).map(this::hydrateSvgDataIfMissing);
    }

    private KanjiDictionary hydrateSvgDataIfMissing(KanjiDictionary kanji) {
        if (kanji == null) return null;
        if (kanji.getSvgData() != null && kanji.getSvgData().contains("<path")) {
            return kanji;
        }
        String hex = kanji.getUnicodeHex();
        if (hex == null || hex.isBlank()) {
            String ch = kanji.getKanjiCharacter();
            if (ch == null || ch.isBlank()) return kanji;
            hex = String.format("%05x", ch.codePointAt(0));
        } else {
            hex = hex.trim().toLowerCase();
            if (hex.length() < 5) {
                hex = ("00000" + hex).substring(hex.length());
            }
        }
        String cached = svgFallbackCache.get(hex);
        if (cached != null) {
            kanji.setSvgData(cached);
            return kanji;
        }
        String fetched = fetchKanjiVgFromCdn(hex);
        if (fetched != null && !fetched.isBlank()) {
            svgFallbackCache.put(hex, fetched);
            kanji.setSvgData(fetched);
        }
        return kanji;
    }

    protected String fetchKanjiVgFromCdn(String hex) {
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2500);
        factory.setReadTimeout(3500);
        var restTemplate = new org.springframework.web.client.RestTemplate(factory);
        for (String url : new String[] {
                "https://cdn.jsdelivr.net/gh/KanjiVG/kanjivg@master/kanji/" + hex + ".svg",
                "https://raw.githubusercontent.com/KanjiVG/kanjivg/master/kanji/" + hex + ".svg"
        }) {
            try {
                String body = restTemplate.getForObject(url, String.class);
                if (body != null && body.contains("<path")) {
                    return body;
                }
            } catch (Exception ex) {
                log.debug("Không tải được KanjiVG từ {}: {}", url, ex.getMessage());
            }
        }
        return null;
    }

    private KanjiCardDto toDto(KanjiDictionary k) {
        return KanjiCardDto.builder()
                .id(k.getKanjiId())
                .kanjiChar(k.getKanjiCharacter())
                .unicodeHex(k.getUnicodeHex())
                .strokeCount(k.getStrokeCount())
                .radical(k.getRadical())
                .hanViet(k.getHanViet() != null ? k.getHanViet() : "HÁN TỰ")
                .onyomi(k.getOnyomi() != null ? k.getOnyomi() : "—")
                .kunyomi(k.getKunyomi() != null ? k.getKunyomi() : "—")
                .meaning(k.getMeaning() != null ? k.getMeaning() : "")
                .jlpt(k.getJlptLevel() != null ? k.getJlptLevel().name() : "N5")
                .build();
    }
}
