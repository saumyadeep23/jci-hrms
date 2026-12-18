package in.gov.jci.hrms.ipr;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class IprEmailTemplateTest {
    @Test void receiptPreservesApprovedParagraphsAndTimestamp() {
        String first="Your IPR for the year 2025 has been received in the HRMS on 30-01-2026 17:30:00 IST.";
        String html=IprEmailTemplate.render("IPR 2025 - Acknowledgement of receipt",first+"\n\nThis is for your information and record.");
        assertThat(html).contains("JCI HRMS","The Jute Corporation of India Limited",first,"This is for your information and record.</p>","width=\"100%\"");
        assertThat(html.split("<p style=",-1)).hasSize(3);
    }
    @Test void collectionMessagePreservesLineBreaksAndEscapesMarkup() {
        String html=IprEmailTemplate.render("IPR <2026> & notification","Dear Employee,\r\n\r\nSubmit by 31-01-2027.\r\n1. Save draft\r\n2. Submit\r\n\r\n<script>alert(1)</script>");
        assertThat(html).contains("IPR &lt;2026&gt; &amp; notification","Submit by 31-01-2027.<br />1. Save draft<br />2. Submit","&lt;script&gt;");
        assertThat(html).doesNotContain("<script>","\r");
    }
}
