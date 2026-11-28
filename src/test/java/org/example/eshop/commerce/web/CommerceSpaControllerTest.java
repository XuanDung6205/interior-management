package org.example.eshop.commerce.web;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CommerceSpaControllerTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new CommerceSpaController()).build();

    @Test void knownBrowserDeepLinksForwardToTheReactEntry() throws Exception {
        for (String path : new String[]{"/", "/cart", "/login", "/register", "/account", "/checkout", "/orders", "/orders/123",
                "/orders/123/payments", "/orders/123/returns", "/orders/123/print", "/notifications", "/admin", "/admin/coupons",
                "/admin/orders", "/admin/orders/123", "/admin/orders/123/refunds", "/admin/orders/123/aftercare", "/admin/orders/123/print",
                "/admin/payments", "/admin/payments/123", "/admin/refunds", "/admin/refunds/123",
                "/admin/operations", "/admin/inventory/receipts", "/admin/inventory/operations",
                "/admin/inventory/dispatch", "/admin/inventory/shipments"}) {
            mvc.perform(get(path)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        }
    }

    /** Every React route must survive a refresh or a pasted link in the packaged JAR. */
    @Test void everyReactRouteInAppJsxForwardsToTheReactEntry() throws Exception {
        String app = Files.readString(Path.of("frontend", "src", "App.jsx"));
        Matcher route = Pattern.compile("<Route path=\"([^\"]+)\"").matcher(app);
        int checked = 0;
        while (route.find()) {
            String path = route.group(1);
            if (path.equals("*")) continue;
            String sample = path.replaceAll(":id\\b", "123").replaceAll(":[A-Za-z]+", "demo-slug");
            mvc.perform(get(sample)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
            checked++;
        }
        org.junit.jupiter.api.Assertions.assertTrue(checked > 30, "Expected to read the React routes from App.jsx");
    }

    @Test void apiAssetAndUnknownPathsAreNeverConsumedByTheSpaController() throws Exception {
        for (String path : new String[]{"/api/unknown", "/assets/missing.js", "/images/missing.png",
                "/index.html", "/admin/unknown", "/orders/not-an-id", "/orders/123/unknown"}) {
            mvc.perform(get(path)).andExpect(status().isNotFound());
        }
    }
}
