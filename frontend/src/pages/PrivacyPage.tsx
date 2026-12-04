// The privacy page (YGO-86). Plain static content: it describes what the app actually stores, so update it
// alongside any change that collects something new (a new login provider, analytics, email notifications...).

/** Where people write to about their data. The domain's mail forwards here (Cloudflare Email Routing). */
export const CONTACT_EMAIL = "privacy@ygodraftduel.com";

const UPDATED = "December 4, 2026";

export default function PrivacyPage() {
  return (
    <article className="prose">
      <h1>Privacy</h1>
      <p className="muted small">Last updated {UPDATED}</p>

      <p>
        YGO Draft Duel is a small, non-commercial fan project for running Yu-Gi-Oh! draft leagues with friends.
        We keep only what the site needs to work. We don't sell data, show ads, or use analytics or tracking.
      </p>

      <h2>What we store</h2>
      <ul>
        <li>
          <strong>Your Google sign-in.</strong> When you sign in with Google we receive your Google account ID,
          email address, name and profile picture. We keep the account ID (to recognise you next time) and your
          email address. Your Google name is only used to suggest a username, and the picture only appears
          in your own account menu. We never get your Google password, and we don't keep access to your Google account
          after you've signed in.
        </li>
        <li>
          <strong>Your profile.</strong> Your username and avatar card, and, if you add them, your first and last
          name (shown only to your friends) and your Discord user ID (used to mention you in your league's
          Discord channel).
        </li>
        <li>
          <strong>What you do in the app.</strong> Leagues and seasons you join, draft picks, trades,
          transactions, match results, messages, friend requests and Gauntlet runs. Other players in your
          leagues and Gauntlets see this activity, as the game needs them to.
        </li>
      </ul>

      <h2>Who can see what</h2>
      <p>
        Signed-in players can see your username, avatar and profile. League members see each other's activity
        in that league. Your email address and Google account ID are never shown to other players.
      </p>
      <p>
        If your league's owner connects a Discord channel, league events (picks on the clock, trades,
        results) are posted there under your username, and you're only mentioned if you've added your
        Discord ID and turned mentions on.
      </p>

      <h2>Cookies and browser storage</h2>
      <p>
        We set one cookie to keep you signed in, plus a security token cookie that protects your actions from
        being forged by other sites. Your session ends after 30 days without a visit, and you'll need to sign
        in again every 90 days either way. Your browser also remembers a few display preferences, such as grid
        or table view. There are no advertising or tracking cookies.
      </p>

      <h2>Services we rely on</h2>
      <ul>
        <li><strong>Google</strong>, for sign-in.</li>
        <li><strong>Railway</strong> runs our server and database. <strong>Cloudflare</strong> serves the website and card images and stores our backups. Both keep short-lived technical logs, such as IP addresses, to run their services.</li>
        <li><strong>Discord</strong>, only for leagues that connect a channel.</li>
      </ul>
      <p>
        Card data and images come from YGOPRODeck. Our server downloads them once and serves its own copies,
        so your browser never connects to YGOPRODeck.
      </p>

      <h2>How long we keep it</h2>
      <p>
        Your account and league history stay for as long as you have an account. Database backups are kept
        for 30 days and then deleted.
      </p>

      <h2>Your choices</h2>
      <p>
        You can change your username, name, avatar and Discord ID on your profile at any time. To get a copy
        of your data or delete your account, email <a href={`mailto:${CONTACT_EMAIL}`}>{CONTACT_EMAIL}</a>.
        Deleting your account removes your sign-in, email address and profile. Records other players' seasons
        depend on, such as picks and match results, stay, but with your name removed.
      </p>

      <h2>Changes</h2>
      <p>
        If this page changes in a way that matters, we'll update the date above and let players know in the app.
      </p>
    </article>
  );
}
