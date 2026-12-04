import { Link } from "react-router-dom";

/**
 * The footer on every page (YGO-86): that this is an unofficial fan project, who owns the cards, where the card data
 * comes from, and the privacy page. The trademark line follows the credit Konami prints on its own products.
 */
export default function SiteFooter() {
  return (
    <footer className="site-footer">
      <div className="wrap">
        <p>
          YGO Draft Duel is an unofficial, non-commercial fan project. It is not affiliated with or endorsed by Konami.
        </p>
        <p>
          Yu-Gi-Oh! is a trademark of Konami. Card names, text and artwork ©Studio Dice/SHUEISHA, TV TOKYO, KONAMI.
          Card data and images from <a href="https://ygoprodeck.com" target="_blank" rel="noopener noreferrer">YGOPRODeck</a>.
        </p>
        <nav aria-label="Site"><Link to="/privacy">Privacy</Link></nav>
      </div>
    </footer>
  );
}
