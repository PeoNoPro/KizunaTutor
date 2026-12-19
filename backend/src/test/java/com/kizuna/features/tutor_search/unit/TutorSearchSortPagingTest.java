package com.kizuna.features.tutor_search.unit;

import com.kizuna.core.entity.Tutor;
import com.kizuna.features.tutor_search.dto.TutorSearchCriteriaDTO;
import com.kizuna.features.tutor_search.dto.TutorSearchPageResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

/**
 * Unit test FE-05 / UC-05.01 Search, UC-05.03 Sort - TutorSearchServiceImpl.searchTutors(criteria).
 * Kiểm tra thứ tự sắp xếp và phân trang gửi xuống repository, và cách trả trang kết quả.
 * Điều kiện hiển thị và bộ lọc (Specification) chạy trên DB nên kiểm tra ở test tích hợp, không ở đây.
 */
class TutorSearchSortPagingTest extends TutorSearchUnitTestBase {

    @SuppressWarnings("unchecked")
    private Pageable search(TutorSearchCriteriaDTO criteria) {
        when(repo.findAll(any(Specification.class), any(Pageable.class)))
                .thenAnswer(inv -> new PageImpl<>(List.of(), (Pageable) inv.getArgument(1), 0));
        service.searchTutors(criteria);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repo).findAll(any(Specification.class), pageable.capture());
        return pageable.getValue();
    }

    private static TutorSearchCriteriaDTO sortBy(String sort) {
        TutorSearchCriteriaDTO c = new TutorSearchCriteriaDTO();
        c.setSortBy(sort);
        return c;
    }

    /** Thống kê theo lô: mỗi dòng {tutorId, số học viên, số buổi học thử đã xong}. */
    private void stubStats(Object[]... rows) {
        doAnswer(inv -> {
            RowCallbackHandler handler = inv.getArgument(1);
            for (Object[] row : rows) {
                for (String kind : List.of("ST", "TR")) {
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("tutor_id", UUID.class)).thenReturn((UUID) row[0]);
                    when(rs.getString("kind")).thenReturn(kind);
                    when(rs.getLong("cnt")).thenReturn(((Integer) row["ST".equals(kind) ? 1 : 2]).longValue());
                    handler.processRow(rs);
                }
            }
            return null;
        }).when(jdbc).query(contains("learning_spaces ls WHERE"), any(RowCallbackHandler.class), any(Object[].class));
    }

    private static Tutor ranked(String name, int reviews) {
        Tutor t = tutor(UUID.randomUUID(), name, "Hà Nội");
        t.setTotalReviews(reviews);
        return t;
    }

    @Test @DisplayName("UTCID01: Mặc định / null / giá trị lạ -> lượt đánh giá, rồi số học viên, rồi số buổi học; cắt trang sau khi xếp")
    @SuppressWarnings("unchecked")
    void utcid01_defaultRanking() {
        Tutor few = ranked("few-lessons", 0), many = ranked("many-lessons", 0);
        Tutor students = ranked("more-students", 0), reviewed = ranked("reviewed", 1);
        when(repo.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(few, many, students, reviewed)));
        stubStats(new Object[]{few.getTutorId(), 1, 2}, new Object[]{many.getTutorId(), 1, 4},
                new Object[]{students.getTutorId(), 2, 0}, new Object[]{reviewed.getTutorId(), 0, 0});

        for (String sort : new String[]{"rating", null, "abc"}) {
            assertEquals(List.of("reviewed", "more-students", "many-lessons", "few-lessons"), names(sortBy(sort)));
        }
        TutorSearchCriteriaDTO secondPage = sortBy("rating");
        secondPage.setPage(1);
        secondPage.setSize(3);
        assertEquals(List.of("few-lessons"), names(secondPage));
        assertEquals(4, service.searchTutors(secondPage).getTotalElements());
    }

    private List<String> names(TutorSearchCriteriaDTO c) {
        return service.searchTutors(c).getContent().stream().map(t -> t.getFullName()).toList();
    }

    @Test @DisplayName("UTCID02: Sắp theo kinh nghiệm / mới nhất / giá tăng / giá giảm")
    void utcid02_sortOptions() {
        // Nhiều kinh nghiệm nhất -> experienceYears giảm dần
        {
            assertEquals(Sort.by(Sort.Direction.DESC, "experienceYears"), search(sortBy("exp")).getSort());
        }
        clearInvocations(repo);
        // Mới nhất -> hiện sắp theo experienceYears giảm dần (giống 'nhiều kinh nghiệm', theo code hiện tại)
        {
            assertEquals(Sort.by(Sort.Direction.DESC, "experienceYears"), search(sortBy("newest")).getSort());
        }
        clearInvocations(repo);
        // Giá thấp đến cao -> hourlyRate tăng dần
        {
            assertEquals(Sort.by(Sort.Direction.ASC, "hourlyRate"), search(sortBy("price_asc")).getSort());
        }
        clearInvocations(repo);
        // Giá cao đến thấp -> hourlyRate giảm dần
        {
            assertEquals(Sort.by(Sort.Direction.DESC, "hourlyRate"), search(sortBy("price_desc")).getSort());
        }
    }

    @Test @DisplayName("UTCID03: Mặc định trang 0, 10 kết quả; trang âm / size 0 -> trang 0, size 1")
    void utcid03_paging() {
        // Mặc định trang 0, 10 kết quả mỗi trang
        {
            Pageable p = search(sortBy("exp"));
            assertEquals(0, p.getPageNumber());
            assertEquals(10, p.getPageSize());
        }
        clearInvocations(repo);
        // Trang âm hoặc size 0 -> trang 0, size 1 (không lỗi)
        {
            TutorSearchCriteriaDTO c = sortBy("exp");
            c.setPage(-3);
            c.setSize(0);
            Pageable p = search(c);
            assertEquals(0, p.getPageNumber());
            assertEquals(1, p.getPageSize());
        }
    }

    @Test @DisplayName("UTCID04: 11 kết quả, trang 2 -> trả số trang, tổng và cờ trang cuối từ repository")
    @SuppressWarnings("unchecked")
    void utcid04_pageMetadata() {
        Page<com.kizuna.core.entity.Tutor> page = new PageImpl<>(List.of(), PageRequest.of(1, 10), 11);
        when(repo.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);
        TutorSearchCriteriaDTO c = sortBy("exp");
        c.setPage(1);

        TutorSearchPageResponse res = service.searchTutors(c);

        assertEquals(1, res.getPageNumber());
        assertEquals(11, res.getTotalElements());
        assertEquals(2, res.getTotalPages());
        assertTrue(res.isLast());
    }

    @Test @DisplayName("UTCID05: Không có gia sư khớp -> danh sách rỗng, tổng 0")
    void utcid05_noResult() {
        search(new TutorSearchCriteriaDTO());
        TutorSearchPageResponse res = service.searchTutors(new TutorSearchCriteriaDTO());
        assertTrue(res.getContent().isEmpty());
        assertEquals(0, res.getTotalElements());
    }

    @Test @DisplayName("UTCID06: Có kết quả -> thẻ gia sư có tên, tiêu đề, JLPT, điểm, học phí")
    @SuppressWarnings("unchecked")
    void utcid06_cardContent() {
        when(repo.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(tutor(TUTOR_ID, "Nguyen Van A", "Hà Nội - Cầu Giấy")), PageRequest.of(0, 10), 1));

        var card = service.searchTutors(new TutorSearchCriteriaDTO()).getContent().get(0);

        assertEquals("Nguyen Van A", card.getFullName());
        assertEquals("JLPT teacher", card.getHeadline());
        assertEquals("N1", card.getHighestJlptLevel());
        assertEquals(0, new java.math.BigDecimal("4.5").compareTo(card.getAvgRating()));
        assertEquals(0, new java.math.BigDecimal("200000").compareTo(card.getHourlyRate()));
    }
}
