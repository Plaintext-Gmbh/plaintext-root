/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext;

import ch.plaintext.mailversand.MailAttachment;
import ch.plaintext.modules.ModulApi;

import java.util.List;

/**
 * A mail for {@link SystemMailSender#sendSystemMail(Long, SystemMail)}: sent through the system account, but on behalf of
 * a business (Karte 3222). The sender <b>address</b> is always the one of the account, a foreign one would fail SPF.
 * Line breaks in subject, name or reply address are refused, attachments may have 5 MB in total.
 *
 * @param to          recipient address
 * @param subject     subject
 * @param html        HTML body
 * @param fromName    name shown next to the sender address; {@code null}/blank = name of the account
 * @param replyTo     address for replies; {@code null}/blank = sender address
 * @param attachments files; {@code null} = none. A calendar entry has the type {@code text/calendar; method=REQUEST}
 */
@ModulApi(art = ModulApi.Art.DTO, stabilitaet = ModulApi.Stabilitaet.STABIL)
public record SystemMail(String to, String subject, String html, String fromName, String replyTo,
                         List<MailAttachment> attachments) {
}
