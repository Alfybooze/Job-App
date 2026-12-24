package com.jobradar.app.service;

import com.jobradar.app.service.source.CareerBoard;
import com.jobradar.app.service.source.CareerBoard.Platform;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;

/**
 * The company job boards suggested on the search form. Each group shows a few companies from a larger pool,
 * and the pick changes every {@link #ROTATION}. Everyone sees the same pick at the same time. The first group is
 * companies in the user's own {@link Region}, when the browser's time zone says where that is.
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
                    gh("JetBrains", "jetbrains"), gh("Turing", "turing"))));

    /**
     * Companies hiring in each region, for the "near you" group. Only the user's own region is shown, and like the
     * other groups it shows a few at a time from a larger pool.
     */
    private static final Map<Region, Pool> REGIONAL = new EnumMap<>(Map.of(
            Region.AFRICA, new Pool(Region.AFRICA.label(), 4, List.of(
                    gh("Moniepoint", "moniepoint"), gh("Jumia", "jumia"), gh("Luno", "luno"),
                    ashby("LemFi", "lemfi"), ashby("M-KOPA", "m-kopa"), ashby("Ozow", "ozow"),
                    ashby("Thndr", "thndr"), gh("Takealot", "takealotgroup"),
                    lever("Apollo Agriculture", "apolloagriculture"))),
            Region.EUROPE, new Pool(Region.EUROPE.label(), 5, List.of(
                    gh("Deliveroo", "deliveroo"), gh("GoCardless", "gocardless"), gh("Celonis", "celonis"),
                    gh("Helsing", "helsing"), ashby("DeepL", "deepl"), ashby("Miro", "miro"),
                    gh("Contentful", "contentful"), gh("Trade Republic", "traderepublicbank"), ashby("Pleo", "pleo"),
                    ashby("Synthesia", "synthesia"), gh("Wolt", "wolt"), gh("Wise", "wise"),
                    ashby("GetYourGuide", "getyourguide"), gh("HelloFresh", "hellofresh"), gh("Tide", "tide"),
                    ashby("n8n", "n8n"), ashby("Doctolib", "doctolib"), ashby("Qonto", "qonto"), ashby("Alan", "alan"),
                    ashby("Back Market", "backmarket"), ashby("Mollie", "mollie"), gh("SumUp", "sumup"),
                    gh("trivago", "trivago"), ashby("Lovable", "lovable"), ashby("Dapper Labs", "dapper"))),
            Region.MIDDLE_EAST, new Pool(Region.MIDDLE_EAST.label(), 5, List.of(
                    gh("Careem", "careem"), gh("Tamara", "tamara"), gh("Payoneer", "payoneer"),
                    gh("Similarweb", "similarweb"), gh("Riskified", "riskified"), gh("AppsFlyer", "appsflyer"),
                    gh("Taboola", "taboola"), gh("Via", "via"))),
            Region.ASIA, new Pool(Region.ASIA.label(), 5, List.of(
                    lever("CRED", "cred"), gh("Xendit", "xendit"), gh("Agoda", "agoda"), gh("Groww", "groww"),
                    lever("Meesho", "meesho"), lever("Ninja Van", "ninjavan"), lever("Paytm", "paytm"),
                    gh("InMobi", "inmobi"), ashby("Atlan", "atlan"), lever("Nium", "nium"), gh("Appier", "appier"),
                    gh("Coupang", "coupang"), gh("Karrot", "daangn"), lever("Zeta", "zeta"), gh("Dcard", "dcard"),
                    gh("Thunes", "thunes"))),
            Region.NORTH_AMERICA, new Pool(Region.NORTH_AMERICA.label(), 5, List.of(
                    ashby("Wealthsimple", "wealthsimple"), ashby("1Password", "1password"), gh("Faire", "faire"),
                    ashby("Benchling", "benchling"), lever("Wattpad", "wattpad"), ashby("KOHO", "koho"),
                    gh("Pushpay", "pushpay"), ashby("Zip", "zip"))),
            Region.LATIN_AMERICA, new Pool(Region.LATIN_AMERICA.label(), 5, List.of(
                    gh("Wellhub", "gympass"), gh("Stone", "stone"), gh("Jusbrasil", "jusbrasil"),
                    lever("Fintual", "fintual"), lever("Despegar", "despegar"), ashby("Kueski", "kueski"),
                    gh("Banco Inter", "inter"), lever("Kavak", "kavak"), gh("QuintoAndar", "quintoandar"),
                    gh("Wildlife Studios", "wildlifestudios"), gh("Clara", "clara"), ashby("Addi", "addi"),
                    gh("VTEX", "vtex"), gh("EBANX", "ebanx"))),
            Region.OCEANIA, new Pool(Region.OCEANIA.label(), 4, List.of(
                    ashby("Airwallex", "airwallex"), gh("Culture Amp", "cultureamp"), ashby("Xero", "xero"),
                    gh("Rocket Lab", "rocketlab"), gh("Buildkite", "buildkite"), gh("Eucalyptus", "eucalyptus"),
                    ashby("Airtasker", "airtasker"), gh("Prospa", "prospa"), lever("Mable", "mable"),
                    ashby("Halter", "halter")))));

    /** The groups to show right now; the user's region (if known) first. */
    public List<Group> current(Region region) {
        return at(Instant.now(), region);
    }

    /** The groups shown at the given moment: the same for the whole 30-minute slot it falls in. */
    public List<Group> at(Instant when, Region region) {
        return pick(new Random(Math.floorDiv(when.getEpochSecond(), ROTATION.toSeconds())), region);
    }

    /** A fresh random mix, for the "Shuffle" button on the search form. */
    public List<Group> shuffled(Region region) {
        return pick(new Random(), region);
    }

    private static List<Group> pick(Random random, Region region) {
        List<Group> groups = new ArrayList<>();
        Pool near = region == null ? null : REGIONAL.get(region);
        if (near != null) {
            groups.add(pickFrom(near, random));
        }
        for (Pool pool : POOLS) {
            groups.add(pickFrom(pool, random));
        }
        return groups;
    }

    private static Group pickFrom(Pool pool, Random random) {
        List<Suggestion> shuffled = new ArrayList<>(pool.companies());
        Collections.shuffle(shuffled, random);
        return new Group(pool.label(), List.copyOf(shuffled.subList(0, Math.min(pool.show(), shuffled.size()))));
    }

    /** Every company in every pool, for tests. */
    static List<Suggestion> all() {
        return Stream.concat(POOLS.stream(), REGIONAL.values().stream())
                .flatMap(p -> p.companies().stream()).toList();
    }

    /** How many companies each region has and shows, for tests. */
    static Map<Region, int[]> regionalSizes() {
        Map<Region, int[]> sizes = new EnumMap<>(Region.class);
        REGIONAL.forEach((r, p) -> sizes.put(r, new int[]{p.companies().size(), p.show()}));
        return sizes;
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
