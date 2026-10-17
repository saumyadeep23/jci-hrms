package in.gov.jci.hrms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Per-(unit, department, grade) counter for concurrent-safe business-code
 * sequence generation.  Each row is locked FOR UPDATE before its value is
 * read and incremented within the approval transaction.
 */
@Entity
@Table(name = "post_code_sequence_counters")
public class PostCodeSequenceCounter {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "prefix_key", nullable = false, unique = true, length = 100)
    private String prefixKey;

    @Column(name = "current_value", nullable = false)
    private int currentValue;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected PostCodeSequenceCounter() {
    }

    public PostCodeSequenceCounter(String prefixKey) {
        this.prefixKey = prefixKey;
        this.currentValue = 0;
    }

    public Long getId() { return id; }
    public String getPrefixKey() { return prefixKey; }
    public int getCurrentValue() { return currentValue; }
    public void setCurrentValue(int currentValue) { this.currentValue = currentValue; }

    /** Increments and returns the next sequence value (1-based). */
    public int nextValue() {
        this.currentValue++;
        return this.currentValue;
    }
}
