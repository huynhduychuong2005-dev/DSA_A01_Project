package model;

import java.util.Objects;

public final class Document {
    private final String id;
    private final String title;
    private final String description;
    private final String content;

    public Document(String id, String title, String description, String content) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Document id must not be blank");
        }
        this.id = id.trim();
        this.title = title == null ? "" : title;
        this.description = description == null ? "" : description;
        this.content = content == null ? "" : content;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getContent() {
        return content;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Document other)) {
            return false;
        }
        return id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "Document{id='" + id + "', title='" + title + "'}";
    }
}