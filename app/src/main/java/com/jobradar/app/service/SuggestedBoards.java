package com.jobradar.app.service;

import com.jobradar.app.service.source.CareerBoard;
import com.jobradar.app.service.source.CareerBoard.Platform;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * The company job boards suggested on the search form. Each group shows a few companies from a larger pool,
 * and the pick changes every {@link #ROTATION}. Everyone sees the same pick at the same time.
 *
 * <p>Only boards the scanner can read are listed (Greenhouse, Lever or Ashby), each checked to have open
 * jobs when it was added. Companies with their own careers sites, such as Apple or Oracle, can't be scanned.
 */
@Component
public class SuggestedBoards {

    public static final Duration ROTATION = Duration.ofMinutes(30);

    /** How long a user waits between asking for a new mix by hand. */
    public static final Duration SHUFFLE_COOLDOWN = Duration.ofMinutes(2);

    public record Suggestion(String name, CareerBoard board) {
    }

    public record Group(String label, List<Suggestion> suggestions) {
    }

    private record Pool(String label, int show, List<Suggestion> companies) {
    }

    private static final List<Pool> POOLS = List.of(
            new Pool("Big tech", 6, List.of(
                    gh("Airbnb", "airbnb"), gh("Pinterest", "pinterest"), gh("Reddit", "reddit"),
                    gh("Lyft", "lyft"), gh("Instacart", "instacart"), gh("DoorDash", "doordashusa"),
                    gh("Dropbox", "dropbox"), ashby("Snowflake", "snowflake"), gh("Block", "block"),
                    gh("Okta", "okta"), gh("Twilio", "twilio"), gh("Squarespace", "squarespace"),
                    lever("Palantir", "palantir"), gh("Samsara", "samsara"), gh("Asana", "asana"),
                    gh("Duolingo", "duolingo"), gh("Discord", "discord"), gh("Figma", "figma"),
                    gh("Toast", "toast"))),
            new Pool("AI & data", 6, List.of(
                    gh("Anthropic", "anthropic"), ashby("OpenAI", "openai"), gh("Databricks", "databricks"),
                    gh("Scale AI", "scaleai"), ashby("Cohere", "cohere"), ashby("Perplexity", "perplexity"),
                    ashby("ElevenLabs", "elevenlabs"), ashby("Notion", "notion"), ashby("Replit", "replit"),
                    ashby("Linear", "linear"), gh("Vercel", "vercel"), gh("Datadog", "datadog"),
                    gh("MongoDB", "mongodb"), gh("Cloudflare", "cloudflare"))),
            new Pool("Crypto & web3", 6, List.of(
                    gh("Coinbase", "coinbase"), gh("Binance", "binance"), gh("OKX", "okx"),
                    lever("Crypto.com", "crypto"), gh("Ripple", "ripple"), gh("Gemini", "gemini"),
                    gh("Blockchain.com", "blockchain"), gh("BitGo", "bitgo"), gh("Bitpanda", "bitpanda"),
                    gh("Fireblocks", "fireblocks"), gh("MetaMask", "consensys"), ashby("Uniswap", "uniswap"),
                    ashby("Alchemy", "alchemy"), ashby("Phantom", "phantom"), ashby("Ledger", "ledger"),
                    ashby("Paxos", "paxos"), lever("Anchorage Digital", "anchorage"), lever("MoonPay", "moonpay"),
                    lever("Offchain Labs", "offchainlabs"), gh("Aptos", "aptoslabs"))),
            new Pool("Fintech", 6, List.of(
                    gh("Stripe", "stripe"), gh("Robinhood", "robinhood"), gh("Affirm", "affirm"),
                    gh("Chime", "chime"), gh("Brex", "brex"), ashby("Ramp", "ramp"), ashby("Plaid", "plaid"),
                    gh("Mercury", "mercury"), gh("Monzo", "monzo"), gh("N26", "n26"), gh("Adyen", "adyen"),
                    ashby("Nubank", "nubank"), gh("SoFi", "sofi"), gh("Gusto", "gusto"))),
            new Pool("Remote-friendly", 5, List.of(
                    gh("GitLab", "gitlab"), ashby("Supabase", "supabase"), ashby("PostHog", "posthog"),
                    ashby("Zapier", "zapier"), gh("Elastic", "elastic"), gh("Canonical", "canonical"),
                    gh("Mozilla", "mozilla"), gh("Wikimedia", "wikimedia"), gh("Grafana Labs", "grafanalabs"),
                    gh("JetBrains", "jetbrains"), gh("Turing", "turing"))),
            new Pool("Africa", 4, List.of(
                    gh("Moniepoint", "moniepoint"), gh("Jumia", "jumia"), gh("Luno", "luno"),
                    ashby("LemFi", "lemfi"))));

    /** The groups to show right now. */
    public List<Group> current() {
        return at(Instant.now());
    }

    /** The groups shown at the given moment: the same for the whole 30-minute slot it falls in. */
    public List<Group> at(Instant when) {
        return pick(new Random(Math.floorDiv(when.getEpochSecond(), ROTATION.toSeconds())));
    }

    /** A fresh random mix, for the "Shuffle" button on the search form. */
    public List<Group> shuffled() {
        return pick(new Random());
    }

    private static List<Group> pick(Random random) {
        List<Group> groups = new ArrayList<>();
        for (Pool pool : POOLS) {
            List<Suggestion> shuffled = new ArrayList<>(pool.companies());
            Collections.shuffle(shuffled, random);
            groups.add(new Group(pool.label(), List.copyOf(shuffled.subList(0, Math.min(pool.show(), shuffled.size())))));
        }
        return groups;
    }

    /** Every company in every pool, for tests. */
    static List<Suggestion> all() {
        return POOLS.stream().flatMap(p -> p.companies().stream()).toList();
    }

    private static Suggestion gh(String name, String slug) {
        return new Suggestion(name, new CareerBoard(Platform.GREENHOUSE, slug));
    }

    private static Suggestion lever(String name, String slug) {
        return new Suggestion(name, new CareerBoard(Platform.LEVER, slug));
    }

    private static Suggestion ashby(String name, String slug) {
        return new Suggestion(name, new CareerBoard(Platform.ASHBY, slug));
    }
}
