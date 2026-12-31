package com.jayrodharv.ngosmpwebappspringboot.poll;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.util.MultiValueMap;

public record PollDraft(String startAt, String endAt, int maxSelections, List<Choice> choices) {
    public record Choice(String title, String description, List<Long> images) {}
    public static class Invalid extends RuntimeException {
        public Invalid(String message) { super(message); }
    }

    public static PollDraft from(MultiValueMap<String, String> fields) {
        var titles = fields.getOrDefault("choiceTitle", List.of());
        var descriptions = fields.getOrDefault("choiceDescription", List.of());
        var choices = new ArrayList<Choice>();
        if (titles.size() > 20) throw new Invalid("Use no more than 20 options.");
        try {
            for (int i = 0; i < titles.size(); i++) {
                String description = i < descriptions.size() ? descriptions.get(i).strip() : "";
                var images = fields.getOrDefault("image" + i, List.of()).stream().map(Long::valueOf).distinct().toList();
                choices.add(new Choice(titles.get(i).strip(), description, images));
            }
            String limit = fields.getFirst("maxSelections");
            return new PollDraft(fields.getFirst("startAt"), fields.getFirst("endAt"),
                    limit == null ? 1 : Integer.parseInt(limit), choices);
        } catch (NumberFormatException ex) {
            throw new Invalid("Check the selection limit and attached images.");
        }
    }

    public static LocalDateTime time(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            LocalDateTime result = LocalDateTime.parse(value);
            if (result.getYear() < 1000 || result.getYear() > 9999) throw new Invalid("Check the voting year.");
            return result;
        } catch (DateTimeParseException ex) {
            throw new Invalid("Enter a valid date and time.");
        }
    }

    public List<Choice> validated(boolean publish, LocalDateTime now) {
        var start = time(startAt);
        var end = time(endAt);
        if (end != null && start != null && !end.isAfter(start)) throw new Invalid("End time must follow start time.");
        if (publish && end != null && !end.isAfter(now)) throw new Invalid("Choose an end time in the future.");
        var options = choices.stream().filter(c -> !c.title().isEmpty() || !c.description().isEmpty() || !c.images().isEmpty()).toList();
        if (publish && options.size() < 2) throw new Invalid("Add at least two options before publishing.");
        if (maxSelections < 1 || maxSelections > 20 || (publish && maxSelections > options.size())) {
            throw new Invalid("The selection limit must be at least one and cannot exceed the number of options.");
        }
        var names = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (Choice choice : options) {
            if (!names.add(choice.title())) throw new Invalid("Each option needs a different name.");
            if (choice.title().isBlank() || choice.title().length() > 255 || choice.description().length() > 2000) {
                throw new Invalid("Give each option a name (up to 255 characters) and limit descriptions to 2,000 characters.");
            }
        }
        return options;
    }
}
