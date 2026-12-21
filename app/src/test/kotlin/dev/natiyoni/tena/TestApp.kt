package dev.natiyoni.tena

/** The app without WorkManager, which needs a real device. */
class TestApp : TenaApp() {
    override fun startBackgroundSync() = Unit
    override fun changed() = Unit
}
