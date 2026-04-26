package com.example.agri_guideai

sealed class Screen(val route: String) {
    object Dashboard : Screen("dashboard")
    object CropScan : Screen("crop_scan")
    object SoilTest : Screen("soil_test")
    object CultivationPlanner : Screen("cultivation_planner")
    object Weather : Screen("weather")
    object IrrigationPlanner : Screen("irrigation")
    object Settings : Screen("settings")
    object History : Screen("history")
    object Login : Screen("login")
    object LocalDataViewer : Screen("local_data_viewer")
    object FirestoreDataViewer : Screen("firestore_data_viewer")
    object SavedRoadmapDetail : Screen("saved_roadmap_detail/{docId}") {
        const val ARG_DOC_ID = "docId"
        fun createRoute(docId: String): String = "saved_roadmap_detail/$docId"
    }
    object LocalRoadmapDetail : Screen("local_roadmap_detail/{localId}") {
        const val ARG_LOCAL_ID = "localId"
        fun createRoute(localId: Long): String = "local_roadmap_detail/$localId"
    }
}
