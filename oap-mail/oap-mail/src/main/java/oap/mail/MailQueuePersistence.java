package oap.mail;

public interface MailQueuePersistence extends Iterable<Message> {
    /**
     * Idempotent by {@link Message#id}: a message with an id already in the queue is ignored.
     */
    void add( Message message );

    /**
     * Persists the changed retry state ({@link Message#attempts}, {@link Message#nextAttempt}) of a queued message.
     */
    void update( Message message );

    int size();
}
