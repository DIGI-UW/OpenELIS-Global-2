package org.openelisglobal.notifications.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import org.openelisglobal.systemuser.valueholder.SystemUser;

@Entity
@Table(name = "notifications")
public class Notification {

    /** The longest message the column holds. */
    public static final int MESSAGE_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "created_date", nullable = false)
    private OffsetDateTime createdDate;

    @Column(name = "read_at")
    private OffsetDateTime readAt;

    @Column(name = "message", nullable = false, length = MESSAGE_LENGTH)
    private String message;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private SystemUser user;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public OffsetDateTime getCreatedDate() {
        return createdDate;
    }

    public void setCreatedDate(OffsetDateTime createdDate) {
        this.createdDate = createdDate;
    }

    public OffsetDateTime getReadAt() {
        return readAt;
    }

    public void setReadAt(OffsetDateTime readAt) {
        this.readAt = readAt;
    }

    /**
     * Fits the message to its column, ending a longer one with an ellipsis. A
     * message naming the orders a results save added tests to outgrew the column,
     * and the save answered with an error after its results were stored.
     */
    @PrePersist
    @PreUpdate
    void fitMessageToColumn() {
        if (message != null && message.length() > MESSAGE_LENGTH) {
            message = message.substring(0, MESSAGE_LENGTH - 1) + "\u2026";
        }
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public SystemUser getUser() {
        return user;
    }

    public void setUser(SystemUser user) {
        this.user = user;
    }

    @Override
    public String toString() {
        return "Notification{" + "id=" + id + ", createdDate=" + createdDate + ", readAt=" + readAt + ", message='"
                + message + '\'' + ", user=" + (user != null ? user.toString() : "null") + '}';
    }
}
