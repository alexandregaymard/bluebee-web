package io.github.alexandregaymard.mesbalises;

/** Décide si une balise est à portée. Les temps sont en millisecondes depuis le démarrage du téléphone. */
class Presence {
    /** La balise s'annonce toutes les 1,3 s environ : 90 s de silence ne sont pas un simple raté. */
    static final long AWAY_MS = 90_000;
    /** Après un départ, il faut la revoir pendant ce temps, pour ne pas alerter en boucle en limite de portée. */
    static final long BACK_MS = 20_000;
    /** Après une interruption de l'écoute, on réécoute au moins ce temps avant de conclure. */
    static final long LISTEN_MS = 30_000;

    boolean near;
    private boolean hasLeft;
    private long last = -1, since, listening = -LISTEN_MS;

    /** Signal reçu. Renvoie vrai si la balise vient d'arriver à portée. */
    boolean seen(long now) {
        if (last < 0 || now - last > AWAY_MS) since = now;
        last = now;
        if (near || hasLeft && now - since < BACK_MS) return false;
        near = true;
        return true;
    }

    /** L'écoute était coupée jusqu'à maintenant (téléphone endormi, connexion en cours) : ce silence ne compte pas. */
    void deaf(long now) { listening = now; }

    /** À portée, mais silencieuse depuis trop longtemps : il faut rester éveillé pour trancher. */
    boolean doubtful(long now) { return near && now - last > AWAY_MS; }

    /** Une balise partie vient de se manifester : il faut rester éveillé pour confirmer son retour. */
    boolean returning(long now) { return !near && last >= 0 && now - last < BACK_MS; }

    /** Renvoie vrai une seule fois, quand la balise vient de disparaître. */
    boolean left(long now) {
        if (!doubtful(now) || now - listening < LISTEN_MS) return false;
        near = false;
        hasLeft = true;
        return true;
    }

    /** À appeler quand le téléphone ne peut plus écouter : ce silence-là ne prouve rien. */
    void reset() {
        near = hasLeft = false;
        last = -1;
    }
}
