package pt.carril.app

/** Altera estes valores antes de publicar a app. */
object Config {
    /** Email para onde vão as mensagens do ecrã "Contacto". */
    const val CONTACT_EMAIL = "joaocferreira4231@gmail.com"

    /** Repositório do projeto (aparece no ecrã "Sobre"). */
    const val REPO_URL = "https://github.com/jojoferr666/CarrilPT-Android"

    /** Rede ferroviária publicada todas as semanas pela Action "Publicar rede ferroviária". */
    const val RAILNET_URL = "$REPO_URL/releases/download/rede/railnet.json.gz"

    /**
     * Política de privacidade e termos publicados (docs/privacidade.html e docs/termos.html
     * no GitHub Pages do repositório).
     */
    const val PRIVACY_URL = "https://jojoferr666.github.io/CarrilPT-Android/privacidade.html"
    const val TERMS_URL = "https://jojoferr666.github.io/CarrilPT-Android/termos.html"

    /** Página para ver uma viagem partilhada em direto (docs/v/ no GitHub Pages). */
    const val SHARE_URL = "https://jojoferr666.github.io/CarrilPT-Android/v/"

    /** Página de download e ficheiro com a última versão (docs/app/, escrito pela Action "Publicar versão"). */
    const val DOWNLOAD_URL = "https://jojoferr666.github.io/CarrilPT-Android/app/"
    const val VERSION_URL = "${DOWNLOAD_URL}version.json"

    const val TRAINSTATUS_URL = "https://trainstatus.pt"
    const val TRAINSTATUS_DONATE_URL = "https://trainstatus.pt/donate"
    const val COMBOIOS_LIVE_URL = "https://comboios.live"
    const val COMBOIOS_LIVE_REPO = "https://github.com/joaodcp/cp-rt-ui"
    const val GTFS_ENHANCED_REPO = "https://github.com/joaodcp/cp-gtfs-enhanced"
    const val IP_URL = "https://www.infraestruturasdeportugal.pt/negocios-e-servicos/horarios"
    const val OPENFREEMAP_URL = "https://openfreemap.org"
    const val OSM_COPYRIGHT_URL = "https://www.openstreetmap.org/copyright"
}
