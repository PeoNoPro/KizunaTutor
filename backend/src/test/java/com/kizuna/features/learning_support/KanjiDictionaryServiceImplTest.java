package com.kizuna.features.learning_support;

import com.kizuna.features.learning_support.dto.KanjiCardDto;
import com.kizuna.features.learning_support.entity.JlptLevel;
import com.kizuna.features.learning_support.entity.KanjiDictionary;
import com.kizuna.features.learning_support.repository.KanjiDictionaryRepository;
import com.kizuna.features.learning_support.service.impl.KanjiDictionaryServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Kanji Dictionary Service Radical & Search Unit Tests")
class KanjiDictionaryServiceImplTest {

    private KanjiDictionaryRepository kanjiRepository;
    private KanjiDictionaryServiceImpl service;
    private Pageable pageable;

    @BeforeEach
    void setUp() {
        kanjiRepository = Mockito.mock(KanjiDictionaryRepository.class);
        service = new KanjiDictionaryServiceImpl(kanjiRepository);
        pageable = PageRequest.of(0, 18);
    }

    private KanjiDictionary sampleKanji(String ch, String radical, short strokes) {
        return KanjiDictionary.builder()
                .kanjiId(UUID.randomUUID())
                .kanjiCharacter(ch)
                .radical(radical)
                .strokeCount(strokes)
                .jlptLevel(JlptLevel.N5)
                .build();
    }

    @Test
    @DisplayName("Tìm 1 ký tự Kanji ở keyword khi không chọn bộ -> Dùng shortcut searchByExactCharacter")
    void searchKanji_exactKeywordWithoutRadical_shouldUseExactCharacterShortcut() {
        Page<KanjiDictionary> exactPage = new PageImpl<>(List.of(sampleKanji("木", "木", (short) 4)), pageable, 1);
        when(kanjiRepository.searchByExactCharacter("木", null, null, null, null, pageable))
                .thenReturn(exactPage);

        Page<KanjiCardDto> res = service.searchKanji("木", null, null, null, null, null, pageable);

        assertEquals(1, res.getTotalElements());
        assertEquals("木", res.getContent().get(0).getKanjiChar());
        verify(kanjiRepository).searchByExactCharacter("木", null, null, null, null, pageable);
        verify(kanjiRepository, never()).searchKanjiWithFilters(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Lọc theo bộ thủ gốc (木) -> Bỏ qua exact shortcut và tìm cả kvg:element lẫn kvg:original")
    void searchKanji_withBaseRadical_shouldBypassExactShortcutAndQueryComponents() {
        Page<KanjiDictionary> paged = new PageImpl<>(
                List.of(sampleKanji("木", "木", (short) 4), sampleKanji("休", "亻", (short) 6)),
                pageable,
                2
        );
        when(kanjiRepository.searchKanjiWithFilters(
                isNull(),
                eq("木"),
                eq(""),
                eq("%kvg:element=\"木\"%"),
                eq("%kvg:original=\"木\"%"),
                eq(""),
                eq(""),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(pageable)
        )).thenReturn(paged);

        Page<KanjiCardDto> res = service.searchKanji(null, "木", null, null, null, null, pageable);

        assertEquals(2, res.getTotalElements());
        verify(kanjiRepository, never()).searchByExactCharacter(any(), any(), any(), any(), any(), any());
        verify(kanjiRepository).searchKanjiWithFilters(
                isNull(),
                eq("木"),
                eq(""),
                eq("%kvg:element=\"木\"%"),
                eq("%kvg:original=\"木\"%"),
                eq(""),
                eq(""),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(pageable)
        );
    }

    @Test
    @DisplayName("Lọc theo bộ biến thể riêng (氵, 亻) -> Chỉ tìm kvg:element, không tự trộn kvg:original")
    void searchKanji_withVariantOnlyRadical_shouldNotIncludeOriginalAttribute() {
        Page<KanjiDictionary> paged = new PageImpl<>(List.of(sampleKanji("海", "氵", (short) 9)), pageable, 1);
        when(kanjiRepository.searchKanjiWithFilters(
                isNull(),
                eq("氵"),
                eq(""),
                eq("%kvg:element=\"氵\"%"),
                eq(""),
                eq(""),
                eq(""),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(pageable)
        )).thenReturn(paged);

        Page<KanjiCardDto> res = service.searchKanji(null, "氵", null, null, null, null, pageable);

        assertEquals(1, res.getTotalElements());
        assertEquals("海", res.getContent().get(0).getKanjiChar());
    }

    @Test
    @DisplayName("Lọc bộ Sước (辶 / ⻌) -> Tự động mở rộng khớp cả hai mã Unicode")
    void searchKanji_withSuocRadical_shouldExpandBothUnicodeForms() {
        Page<KanjiDictionary> paged = new PageImpl<>(List.of(sampleKanji("道", "⻌", (short) 12)), pageable, 1);
        when(kanjiRepository.searchKanjiWithFilters(
                isNull(),
                eq("辶"),
                eq("⻌"),
                eq("%kvg:element=\"辶\"%"),
                eq("%kvg:original=\"辶\"%"),
                eq("%kvg:element=\"⻌\"%"),
                eq("%kvg:original=\"⻌\"%"),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq(pageable)
        )).thenReturn(paged);

        Page<KanjiCardDto> res = service.searchKanji(null, "辶", null, null, null, null, pageable);

        assertEquals(1, res.getTotalElements());
        assertEquals("道", res.getContent().get(0).getKanjiChar());
    }

    @Test
    @DisplayName("Tham số radical không hợp lệ hoặc chứa wildcard -> Trả trang rỗng, không truy vấn DB")
    void searchKanji_withInvalidOrWildcardRadical_shouldReturnEmptyPageWithoutQueryingDb() {
        Page<KanjiCardDto> res = service.searchKanji(null, "%_ab", null, null, null, null, pageable);

        assertTrue(res.isEmpty());
        verifyNoInteractions(kanjiRepository);
    }

    @Test
    @DisplayName("Kết hợp keyword + radical + JLPT + khoảng số nét -> Truyền độc lập xuống Repository và không shortcut")
    void searchKanji_withKeywordAndRadicalAndStrokeRange_shouldPassAllFiltersSeparately() {
        Page<KanjiDictionary> paged = new PageImpl<>(List.of(sampleKanji("海", "氵", (short) 9)), pageable, 1);
        when(kanjiRepository.searchKanjiWithFilters(
                eq("海"),
                eq("氵"),
                eq(""),
                eq("%kvg:element=\"氵\"%"),
                eq(""),
                eq(""),
                eq(""),
                eq("N5"),
                isNull(),
                eq((short) 5),
                eq((short) 12),
                eq(pageable)
        )).thenReturn(paged);

        Page<KanjiCardDto> res = service.searchKanji("海", "氵", "n5", null, (short) 5, (short) 12, pageable);

        assertEquals(1, res.getTotalElements());
        verify(kanjiRepository, never()).searchByExactCharacter(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("findByCharacter khi svgData trống -> tự nạp từ KanjiVG fallback và cache lại")
    void findByCharacter_whenSvgDataMissing_shouldHydrateAndCache() {
        KanjiDictionary kd = sampleKanji("日", "日", (short) 4);
        kd.setUnicodeHex("065e5");
        when(kanjiRepository.findByKanjiCharacter("日")).thenReturn(java.util.Optional.of(kd));

        class StubKanjiService extends KanjiDictionaryServiceImpl {
            int fetchCount = 0;
            StubKanjiService() { super(kanjiRepository); }
            @Override
            protected String fetchKanjiVgFromCdn(String hex) {
                fetchCount++;
                return "<svg><path d=\"M10,10 L90,90\"/></svg>";
            }
        }

        StubKanjiService stub = new StubKanjiService();
        var first = stub.findByCharacter("日");
        assertTrue(first.isPresent());
        assertTrue(first.get().getSvgData().contains("<path"));
        assertEquals(1, stub.fetchCount);

        kd.setSvgData(null);
        var second = stub.findByCharacter("日");
        assertTrue(second.isPresent());
        assertTrue(second.get().getSvgData().contains("<path"));
        assertEquals(1, stub.fetchCount);
    }

    @Test
    @DisplayName("findByCharacter khi CDN lỗi lần đầu -> không cache rỗng, lần sau gọi lại được")
    void findByCharacter_whenCdnFailsOnce_shouldRetryAndCacheOnSuccess() {
        KanjiDictionary kd = sampleKanji("本", "木", (short) 5);
        kd.setUnicodeHex("0672c");
        when(kanjiRepository.findByKanjiCharacter("本")).thenReturn(java.util.Optional.of(kd));

        class FlakyCdnService extends KanjiDictionaryServiceImpl {
            int fetchCount = 0;
            FlakyCdnService() { super(kanjiRepository); }
            @Override
            protected String fetchKanjiVgFromCdn(String hex) {
                fetchCount++;
                return fetchCount == 1 ? null : "<svg><path d=\"M10,10 L90,90\"/></svg>";
            }
        }

        FlakyCdnService stub = new FlakyCdnService();
        var first = stub.findByCharacter("本");
        assertTrue(first.isPresent());
        assertNull(first.get().getSvgData());
        assertEquals(1, stub.fetchCount);

        var second = stub.findByCharacter("本");
        assertTrue(second.isPresent());
        assertNotNull(second.get().getSvgData());
        assertTrue(second.get().getSvgData().contains("<path"));
        assertEquals(2, stub.fetchCount);

        kd.setSvgData(null);
        var third = stub.findByCharacter("本");
        assertTrue(third.isPresent());
        assertTrue(third.get().getSvgData().contains("<path"));
        assertEquals(2, stub.fetchCount);
    }
}
