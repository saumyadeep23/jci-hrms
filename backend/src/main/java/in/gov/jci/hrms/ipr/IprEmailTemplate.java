package in.gov.jci.hrms.ipr;

import org.springframework.web.util.HtmlUtils;
import java.util.Arrays;
import java.util.stream.Collectors;

/** IPR queue bodies remain approved plain text. Escape and format only at delivery. */
public final class IprEmailTemplate {
    private IprEmailTemplate() {}
    public static String render(String subject,String body) {
        String normalized=(body==null?"":body).replace("\r\n","\n").replace('\r','\n');
        String paragraphs=Arrays.stream(normalized.split("\\n[ \\t]*\\n",-1))
            .map(p->"<p style=\"margin:0 0 16px;font-size:14px;line-height:1.7;color:#334155;\">"
                +HtmlUtils.htmlEscape(p,"UTF-8").replace("\n","<br />")+"</p>")
            .collect(Collectors.joining());
        return """
            <!doctype html><html lang="en"><head><meta charset="UTF-8" />
            <meta name="viewport" content="width=device-width, initial-scale=1" /></head>
            <body style="margin:0;padding:24px 12px;background:#f1f5f9;font-family:Arial,Helvetica,sans-serif;">
            <table role="presentation" width="100%%" cellspacing="0" cellpadding="0"><tr><td align="center">
            <table role="presentation" width="640" cellspacing="0" cellpadding="0" style="width:100%%;max-width:640px;background:#ffffff;border:1px solid #e2e8f0;border-radius:8px;">
            <tr><td style="padding:22px 28px;background:#0b4d2c;color:#ffffff;">
            <div style="font-size:20px;font-weight:bold;">JCI HRMS</div>
            <div style="margin-top:5px;font-size:12px;line-height:1.6;">The Jute Corporation of India Limited</div>
            </td></tr><tr><td style="padding:28px;">
            <h1 style="margin:0 0 22px;font-size:18px;line-height:1.5;color:#0b4d2c;">%s</h1>
            %s
            </td></tr><tr><td style="padding:16px 28px;border-top:1px solid #e2e8f0;font-size:12px;line-height:1.6;color:#64748b;">Immovable Property Return &middot; JCI HRMS</td></tr>
            </table></td></tr></table></body></html>
            """.formatted(HtmlUtils.htmlEscape(subject==null?"IPR notification":subject,"UTF-8"),paragraphs);
    }
}
