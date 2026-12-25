package app.potoq.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.Vendor
import com.android.tools.lint.detector.api.CURRENT_API

class PotoqIssueRegistry : IssueRegistry() {
    override val issues = listOf(NetworkOutsideDownloadDetector.ISSUE, DirectLogDetector.ISSUE)
    override val api: Int = CURRENT_API
    override val minApi: Int = 12
    override val vendor = Vendor(vendorName = "Potoq", identifier = "potoq")
}
