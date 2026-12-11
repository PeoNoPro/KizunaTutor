package com.kizuna.features.learning_content;

import com.kizuna.core.dto.PageResponse;
import com.kizuna.core.exception.BusinessException;
import com.kizuna.features.learning_content.repository.ContentImportHistoryRepository;
import com.kizuna.features.learning_content.repository.LearningContentRepository;
import com.kizuna.features.learning_content.service.ContentType;
import com.kizuna.features.learning_content.service.impl.LearningContentServiceImpl;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** FE-19: sửa / xóa từng mục trong kho học liệu (specs/019-learning-content-edit). */
class LearningContentEditTest {

    private final LearningContentRepository store = mock(LearningContentRepository.class);
    private final ContentImportHistoryRepository browse = mock(ContentImportHistoryRepository.class);
    private final LearningContentServiceImpl service =
            new LearningContentServiceImpl(store, browse, mock(PlatformTransactionManager.class));
    private final UUID officer = UUID.randomUUID();

    private static Map<String, String> vocab(String word, String reading, String meaning) {
        Map<String, String> m = new HashMap<>();
        m.put("word", word);
        m.put("reading", reading);
        m.put("meaning", meaning);
        return m;
    }

    private static Map<String, String> kanji(String ch, String strokes, boolean strokeData) {
        Map<String, String> m = new HashMap<>();
        m.put("character", ch);
        m.put("meaning", "Gặp");
        m.put("strokes", strokes);
        m.put("hasStrokeData", String.valueOf(strokeData));
        return m;
    }

    private static int status(Throwable e) {
        return ((BusinessException) e).status();
    }

    @Nested
    class Update {

        @Test
        void validVocabularyIsSavedLoggedAndReturned() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));
            when(browse.findItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(Map.of("id", 7L, "meaning", "Gặp gỡ")));

            Map<String, Object> item = service.updateItem("vocabulary", "7",
                    Map.of("word", " 会う ", "reading", "あう", "meaning", "Gặp gỡ", "jlpt", "n5", "unknown", "x"), officer);

            ArgumentCaptor<Map<String, String>> saved = ArgumentCaptor.captor();
            verify(store).lock(ContentType.VOCABULARY);
            verify(store).update(eq(ContentType.VOCABULARY), eq(7L), saved.capture());
            assertThat(saved.getValue()).containsEntry("word", "会う").containsEntry("jlpt", "N5").doesNotContainKey("unknown");
            ArgumentCaptor<Map<String, Object>> details = ArgumentCaptor.captor();
            verify(browse).logChange(eq(officer), eq("LEARNING_CONTENT_UPDATE"), eq(ContentType.VOCABULARY), isNull(), details.capture());
            assertThat(details.getValue()).containsEntry("item", "会う (あう)").containsKeys("before", "after");
            assertThat(item).containsEntry("meaning", "Gặp gỡ");
        }

        @Test
        void emptyReadingTakesTheWordLikeImport() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("あう", "あう", "Gặp")));
            when(browse.findItem(any(), any())).thenReturn(Optional.of(Map.of()));

            service.updateItem("vocabulary", "7", Map.of("word", "あう", "reading", " ", "meaning", "Gặp"), officer);

            verify(store).vocabularyExists("あう", "あう", 7L);
        }

        @Test
        void missingRequiredFieldIsRejected() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));

            assertThatThrownBy(() -> service.updateItem("vocabulary", "7", Map.of("word", "会う", "meaning", "  "), officer))
                    .isInstanceOf(BusinessException.class).hasMessage("Thiếu Nghĩa tiếng Việt.");
            verify(store, never()).update(any(), any(), any());
        }

        @Test
        void invalidJlptIsRejected() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));

            assertThatThrownBy(() -> service.updateItem("vocabulary", "7",
                    Map.of("word", "会う", "meaning", "Gặp", "jlpt", "N6"), officer))
                    .hasMessageContaining("chỉ nhận N1 – N5");
        }

        @Test
        void duplicateVocabularyIsConflict() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));
            when(store.vocabularyExists("見る", "みる", 7L)).thenReturn(true);

            assertThatThrownBy(() -> service.updateItem("vocabulary", "7",
                    Map.of("word", "見る", "reading", "みる", "meaning", "Nhìn"), officer))
                    .satisfies(e -> assertThat(status(e)).isEqualTo(409))
                    .hasMessage("Từ 見る (みる) đã có trong kho học liệu.");
            verify(store, never()).update(any(), any(), any());
        }

        @Test
        void duplicateGrammarCodeIsConflict() {
            Map<String, String> before = new HashMap<>(Map.of("code", "N5-01", "pattern", "〜です", "meaning", "Là"));
            when(store.lockItem(ContentType.GRAMMAR, 3L)).thenReturn(Optional.of(before));
            when(store.grammarCodeExists("n5-02", 3L)).thenReturn(true);

            assertThatThrownBy(() -> service.updateItem("grammar", "3",
                    Map.of("code", "n5-02", "pattern", "〜です", "meaning", "Là"), officer))
                    .satisfies(e -> assertThat(status(e)).isEqualTo(409))
                    .hasMessage("Mã ngữ pháp n5-02 đã có trong kho học liệu.");
        }

        @Test
        void kanjiCharacterCannotChange() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("会", "6", false)));

            assertThatThrownBy(() -> service.updateItem("kanji", id.toString(),
                    Map.of("character", "合", "meaning", "Gặp", "strokes", "6"), officer))
                    .hasMessage("Không đổi được chữ Kanji. Hãy xóa và nhập lại chữ đúng.");
        }

        @Test
        void kanjiWithStrokeDataKeepsStrokeCountButOtherFieldsSave() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("会", "6", true)));
            when(browse.findItem(any(), any())).thenReturn(Optional.of(Map.of()));

            assertThatThrownBy(() -> service.updateItem("kanji", id.toString(),
                    Map.of("meaning", "Gặp", "strokes", "7"), officer))
                    .hasMessage("Chữ này có dữ liệu nét viết nên không đổi được số nét.");

            service.updateItem("kanji", id.toString(), Map.of("meaning", "Gặp gỡ, hội", "strokes", "6", "jlpt", "N4"), officer);
            verify(store).update(eq(ContentType.KANJI), eq(id), argThat(v -> "会".equals(v.get("character"))
                    && "Gặp gỡ, hội".equals(v.get("meaning"))));
            verify(browse).logChange(eq(officer), eq("LEARNING_CONTENT_UPDATE"), eq(ContentType.KANJI), eq(id), any());
        }

        @Test
        void kanjiWithoutStrokesIsRejected() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("丆", "2", false)));

            assertThatThrownBy(() -> service.updateItem("kanji", id.toString(), Map.of("meaning", "Nét"), officer))
                    .hasMessage("Thiếu Số nét.");
        }

        @Test
        void missingOrMalformedIdIsNotFound() {
            when(store.lockItem(ContentType.VOCABULARY, 9L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateItem("vocabulary", "9", Map.of("word", "a", "meaning", "b"), officer))
                    .satisfies(e -> assertThat(status(e)).isEqualTo(404))
                    .hasMessage("Không tìm thấy mục học liệu này. Có thể mục đã bị xóa.");
            assertThatThrownBy(() -> service.updateItem("kanji", "abc", Map.of(), officer))
                    .satisfies(e -> assertThat(status(e)).isEqualTo(404));
            assertThatThrownBy(() -> service.updateItem("grammar", "x1", Map.of(), officer))
                    .satisfies(e -> assertThat(status(e)).isEqualTo(404));
            assertThatThrownBy(() -> service.updateItem("other", "1", Map.of(), officer))
                    .hasMessage("Loại học liệu không hợp lệ.");
        }
    }

    @Nested
    class Delete {

        @Test
        void vocabularyIsDeletedAndLogged() {
            when(store.lockItem(ContentType.VOCABULARY, 7L)).thenReturn(Optional.of(vocab("会う", "あう", "Gặp")));

            assertThat(service.deleteItem("vocabulary", "7", officer)).isEqualTo("会う (あう)");

            verify(store).lock(ContentType.VOCABULARY);
            verify(store).delete(ContentType.VOCABULARY, 7L);
            verify(browse).logChange(eq(officer), eq("LEARNING_CONTENT_DELETE"), eq(ContentType.VOCABULARY), isNull(),
                    argThat(d -> "会う (あう)".equals(d.get("item")) && !d.containsKey("after")));
        }

        @Test
        void kanjiWithStrokeDataIsDeletedAndLogMarksIt() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("会", "6", true)));

            assertThat(service.deleteItem("kanji", id.toString(), officer)).isEqualTo("会");

            verify(store).delete(ContentType.KANJI, id);
            verify(browse).logChange(eq(officer), eq("LEARNING_CONTENT_DELETE"), eq(ContentType.KANJI), eq(id),
                    argThat(d -> Boolean.TRUE.equals(d.get("hadStrokeData"))));
        }

        @Test
        void kanjiWithoutStrokeDataIsDeleted() {
            UUID id = UUID.randomUUID();
            when(store.lockItem(ContentType.KANJI, id)).thenReturn(Optional.of(kanji("丆", "2", false)));

            assertThat(service.deleteItem("kanji", id.toString(), officer)).isEqualTo("丆");
            verify(store).delete(ContentType.KANJI, id);
            verify(browse).logChange(any(), any(), any(), any(), argThat(d -> !d.containsKey("hadStrokeData")));
        }

        @Test
        void alreadyDeletedIsNotFound() {
            when(store.lockItem(ContentType.GRAMMAR, 3L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deleteItem("grammar", "3", officer))
                    .satisfies(e -> assertThat(status(e)).isEqualTo(404));
        }
    }

    @Nested
    class HistoryItems {

        @Test
        void returnsItemsOfTheImportWithSafePageSize() {
            UUID log = UUID.randomUUID();
            PageResponse<Map<String, Object>> page = new PageResponse<>(List.of(Map.of("id", 1L)), 0, 10, 1, 1);
            when(browse.importItems(log, 0, 10)).thenReturn(Optional.of(page));

            assertThat(service.historyItems(log, -1, 7)).isSameAs(page);
        }

        @Test
        void unknownImportIsNotFound() {
            UUID log = UUID.randomUUID();
            when(browse.importItems(eq(log), anyInt(), anyInt())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.historyItems(log, 0, 10)).isInstanceOf(BusinessException.class);
        }
    }
}
