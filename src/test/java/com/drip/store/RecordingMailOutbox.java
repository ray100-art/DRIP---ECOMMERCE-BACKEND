package com.drip.store;

import com.drip.store.service.MailOutbox;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Keeps emails in memory instead of sending them, so tests can read them. */
class RecordingMailOutbox implements MailOutbox {

    record Mail(String from, String to, String subject, String text, String html) {}

    final List<Mail> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(String from, String to, String subject, String text, String html) {
        sent.add(new Mail(from, to, subject, text, html));
    }

    List<Mail> to(String address) {
        return sent.stream().filter(m -> m.to().equals(address)).toList();
    }
}
