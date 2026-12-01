package com.elsaidi.TalebSaidi.catalog.domain;

/**
 * Instructional delivery mode of a {@link Lesson} (Wave 04 — ISS-11.3):
 * <ul>
 *   <li>{@link #VIDEO}: requires a {@code READY} video asset; completion enforces the 60% watched-time rule.</li>
 *   <li>{@link #READING}: requires approved instructional text ({@code contentText}) or at least one study attachment;
 *       does not require a video asset and completes upon student reading confirmation without the 60% video rule.</li>
 *   <li>{@link #MIXED}: requires BOTH a {@code READY} video asset AND reading text/attachment; enforces 60% video rule.</li>
 * </ul>
 */
public enum LessonDeliveryType {
    VIDEO,
    READING,
    MIXED
}
