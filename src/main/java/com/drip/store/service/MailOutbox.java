package com.drip.store.service;

/** Where finished emails go. {@link SmtpMailOutbox} sends them; tests swap in a recorder. */
public interface MailOutbox {

    void send(String from, String to, String subject, String text, String html);
}
