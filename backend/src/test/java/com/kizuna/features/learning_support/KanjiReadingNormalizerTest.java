package com.kizuna.features.learning_support;

import com.kizuna.features.learning_support.util.KanjiReadingNormalizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("KanjiReadingNormalizer Unit Tests")
class KanjiReadingNormalizerTest {

    @Test
    @DisplayName("Chuyển đổi Hiragana chứa ký tự 'こ' sang Romaji 'ko' chính xác")
    void toRomaji_withKoCharacter_shouldConvertProperly() {
        assertEquals("kodomo", KanjiReadingNormalizer.toRomaji("こども"));
        assertEquals("kokoro", KanjiReadingNormalizer.toRomaji("こころ"));
        assertEquals("koko", KanjiReadingNormalizer.toRomaji("ここ"));
    }

    @Test
    @DisplayName("Trích xuất cách đọc chuẩn hóa cho Kanji có âm 'こ' bao gồm cả Hiragana và Romaji")
    void extractNormalizedReadings_withKoReadings_shouldIncludeRomajiKo() {
        List<String> readings = KanjiReadingNormalizer.extractNormalizedReadings("こども", "コ", "TỬ");

        assertTrue(readings.contains("こども"));
        assertTrue(readings.contains("kodomo"));
        assertTrue(readings.contains("こ"));
        assertTrue(readings.contains("ko"));
        assertTrue(readings.contains("tử"));
        assertTrue(readings.contains("tu"));
    }
}
