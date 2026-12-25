package com.martin.aleksandrov.EVChargingStationAPI.models.dtos;

import java.util.List;

public record StationPage<T>(List<T> content, int page, int size, long totalElements,
                             long totalPages, boolean first, boolean last) {
    public static <T> StationPage<T> of(List<T> content, int page, int size, long total) {
        long pages = Math.ceilDiv(total, size);
        return new StationPage<>(List.copyOf(content), page, size, total, pages, page == 0, page + 1L >= pages);
    }
}
