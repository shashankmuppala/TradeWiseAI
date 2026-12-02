package com.tradewise.notification;

/** Sends only to the configured owner chat. The poster is not called for any other chat. */
public final class TelegramClient {

    private final String configuredChatId;
    private final Poster poster;

    public TelegramClient(String configuredChatId, Poster poster) {
        this.configuredChatId = configuredChatId;
        this.poster = poster;
    }

    public void send(String requestedChatId, String text) {
        NotificationPolicy.requireOwnerChat(configuredChatId, requestedChatId);
        poster.post(text);
    }

    public interface Poster {
        void post(String text);
    }
}
