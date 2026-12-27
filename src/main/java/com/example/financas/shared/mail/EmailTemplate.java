package com.example.financas.shared.mail;

import org.springframework.web.util.HtmlUtils;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Layout comum dos e-mails (#174), em HTML e em texto puro. Todo valor inserido no HTML e escapado, e a
 * substituicao acontece em uma unica passada: um valor que contenha um marcador nao e reprocessado.
 */
final class EmailTemplate {

    record Content(String text, String html) {
    }

    private static final String FOOTER = "Mensagem automática do PredictIA.";

    private static final Pattern MARKER = Pattern.compile("\\{\\{(\\w+)}}");

    private static final String LAYOUT = """
            <!DOCTYPE html>
            <html lang="pt-BR">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="color-scheme" content="light dark">
            <meta name="supported-color-schemes" content="light dark">
            <title>{{title}}</title>
            <style>
            @media (prefers-color-scheme: dark) {
              .bg { background-color: #1C1726 !important; }
              .card { background-color: #241F30 !important; border-color: #332C40 !important; }
              .code { background-color: #2C2638 !important; color: #F2F0F7 !important; }
              .text { color: #F2F0F7 !important; }
              .muted { color: #9D97AC !important; }
              .button { background-color: #8C7AE6 !important; color: #0C0910 !important; }
            }
            </style>
            </head>
            <body class="bg" style="margin:0;padding:0;background-color:#F5F3FA;">
            <table role="presentation" class="bg" width="100%" cellpadding="0" cellspacing="0" border="0" style="background-color:#F5F3FA;">
            <tr><td align="center" style="padding:24px 12px;">
            <!--[if mso]><table role="presentation" width="560" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
            <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:560px;font-family:'Plus Jakarta Sans',Arial,sans-serif;">
            <tr><td align="center" style="padding:16px;background-color:#181321;color:#F5F3FA;font-size:20px;font-weight:bold;">PredictIA</td></tr>
            <tr><td style="padding-top:12px;">
            <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
            <tr><td class="card" style="padding:24px;background-color:#FFFFFF;border:1px solid #E3DFEE;border-radius:16px;">
            <h1 class="text" style="margin:0 0 12px;font-size:22px;color:#181321;">{{title}}</h1>
            <p class="text" style="margin:0 0 20px;font-size:16px;line-height:24px;color:#181321;">{{intro}}</p>
            {{highlight}}
            <p class="text" style="margin:20px 0 12px;font-size:14px;line-height:20px;color:#181321;">{{validity}}</p>
            <p class="muted" style="margin:0;font-size:14px;line-height:20px;color:#6B7280;">{{notice}}</p>
            </td></tr>
            </table>
            </td></tr>
            <tr><td class="muted" align="center" style="padding:16px;font-size:12px;color:#5B6170;">{{footer}}</td></tr>
            </table>
            <!--[if mso]></td></tr></table><![endif]-->
            </td></tr>
            </table>
            </body>
            </html>
            """;

    private static final String CODE_BLOCK = """
            <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
            <tr><td class="code" align="center" style="padding:16px 8px;background-color:#ECEAF4;border-radius:10px;font-size:32px;font-weight:bold;letter-spacing:6px;color:#181321;">{{code}}</td></tr>
            </table>""";

    private static final String LINK_BLOCK = """
            <table role="presentation" align="center" cellpadding="0" cellspacing="0" border="0">
            <tr><td class="button" align="center" style="background-color:#4F3A85;border-radius:10px;color:#FFFFFF;">
            <a class="button" href="{{url}}" style="display:inline-block;padding:14px 28px;background-color:#4F3A85;border-radius:10px;color:#FFFFFF;font-size:16px;font-weight:bold;text-decoration:none;">{{label}}</a>
            </td></tr>
            </table>
            <p class="muted" style="margin:16px 0 0;font-size:13px;line-height:20px;color:#6B7280;word-break:break-all;overflow-wrap:anywhere;">Se o botão não funcionar, copie e cole este endereço no navegador:<br>{{url}}</p>""";

    private EmailTemplate() {
    }

    static Content withCode(String title, String intro, String code, String validity, String notice) {
        return build(title, intro, fill(CODE_BLOCK, Map.of("code", escape(code))), code, validity, notice);
    }

    static Content withLink(String title, String intro, String label, String url, String validity, String notice) {
        String highlight = fill(LINK_BLOCK, Map.of("url", escape(url), "label", escape(label)));
        return build(title, intro, highlight, label + ":\n" + url, validity, notice);
    }

    private static Content build(String title, String intro, String highlightHtml, String highlightText,
                                 String validity, String notice) {
        String text = String.join("\n\n", "PredictIA", title, intro, highlightText, validity, notice, FOOTER);
        String html = fill(LAYOUT, Map.of(
                "title", escape(title),
                "intro", escape(intro),
                "highlight", highlightHtml,
                "validity", escape(validity),
                "notice", escape(notice),
                "footer", escape(FOOTER)));
        return new Content(text, html);
    }

    private static String fill(String template, Map<String, String> values) {
        return MARKER.matcher(template)
                .replaceAll(match -> Matcher.quoteReplacement(values.get(match.group(1))));
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
