/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
package ch.plaintext.boot;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;

import java.io.IOException;

@org.springframework.web.bind.annotation.RestController
@Slf4j
@lombok.RequiredArgsConstructor
public class Index {

    private final ch.plaintext.boot.web.HomeSeite homeSeite;

    @GetMapping("/")
    public void getIndex(HttpServletRequest request, HttpServletResponse response) throws IOException {
        // Use the individual start page if it is set validly AND exists - otherwise always
        // index.html. This way no user is locked out of the start page by an empty, invalid or
        // non-existing startpage value (card 1331: "Index.html" looped / -> /Index.html -> /).
        response.sendRedirect(homeSeite.ziel());
    }
}