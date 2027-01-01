package com.fraudwallet.fraud.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fraudwallet.fraud.client.ModelClient;
import com.fraudwallet.fraud.security.CallerIdentity;
import com.fraudwallet.fraud.security.GatewayAuthFilter;
import com.fraudwallet.fraud.service.AnalyticsService;

/**
 * Data for the analyst dashboard. Like the review queue it is reached through the gateway
 * (/api/review/**, analysts only) and the role is checked again here.
 */
@RestController
@RequestMapping("/api/review")
public class DashboardController {

    private final AnalyticsService analytics;

    public DashboardController(AnalyticsService analytics) {
        this.analytics = analytics;
    }

    /** Case and score statistics for the last {@code days} days (1 to 365, default 30), computed from stored data. */
    @GetMapping("/analytics")
    public AnalyticsService.Report analytics(@RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller,
                                             @RequestParam(name = "days", defaultValue = "30") int days) {
        requireAnalyst(caller);
        return analytics.report(days);
    }

    /**
     * The model's identity and its OFFLINE evaluation (held-out SYNTHETIC test set). These are not live
     * results and not proof of real-world performance. 503 if model-service cannot answer.
     */
    @GetMapping("/model")
    public ModelClient.ModelInfo model(@RequestAttribute(GatewayAuthFilter.CALLER_ATTRIBUTE) CallerIdentity caller) {
        requireAnalyst(caller);
        return analytics.modelInfo();
    }

    private static void requireAnalyst(CallerIdentity caller) {
        if (!caller.hasRole(ReviewController.ANALYST_ROLE)) {
            throw new NotAnalystException();
        }
    }
}
