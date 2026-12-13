import pytest
from fastapi.testclient import TestClient

from app.llm import get_chat_model
from app.main import app


@pytest.fixture(scope="module")
def client():
    with TestClient(app) as test_client:
        yield test_client


def test_health(client: TestClient) -> None:
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


def test_prometheus_scrape(client: TestClient) -> None:
    """토큰 없는 GET /actuator/prometheus → Prometheus 텍스트. 직전 요청이 표본으로 남는다."""
    first = client.get("/actuator/prometheus")
    assert first.status_code == 200
    assert "text/plain" in first.headers["content-type"]
    assert "python_info" in first.text
    second = client.get(
        "/actuator/prometheus",
        headers={"Accept": "application/openmetrics-text; version=1.0.0,text/plain;version=0.0.4;q=0.5"},
    )
    assert second.status_code == 200
    assert "http_server_requests_seconds" in second.text
    assert 'uri="/actuator/prometheus"' in second.text


@pytest.mark.parametrize("method,path", [
    ("POST", "/chat"),
    ("GET", "/chat/sessions"),
    ("GET", "/chat/sessions/00000000-0000-0000-0000-000000000001/messages"),
    ("POST", "/chat/confirmations/00000000-0000-0000-0000-000000000001"),
    ("POST", "/chat/messages/1/feedback"),
])
def test_old_chat_routes_removed(client: TestClient, method: str, path: str) -> None:
    """옛 경로 → 404. 루트 MCP 마운트 아래에도 이전 채팅 API나 리다이렉트가 남지 않아야 한다."""
    response = client.request(method, path, json={}, follow_redirects=False)
    assert response.status_code == 404


@pytest.mark.parametrize("method,path", [
    ("POST", "/ai/chat"),
    ("GET", "/ai/chat/sessions"),
    ("GET", "/ai/chat/sessions/00000000-0000-0000-0000-000000000001/messages"),
    ("POST", "/ai/chat/confirmations/00000000-0000-0000-0000-000000000001"),
    ("POST", "/ai/chat/messages/1/feedback"),
])
def test_new_chat_routes_require_original_auth(client: TestClient, method: str, path: str) -> None:
    """새 경로 → 기존 인증 의존성 → 401. DB 접근 전에 다섯 라우트가 실제로 등록되었는지 확인한다."""
    response = client.request(method, path, json={})
    assert response.status_code == 401
    assert response.json()["code"] == "AUTHENTICATION_REQUIRED"


def test_permission_faq_rejects_tenant_token(client: TestClient, token) -> None:
    """권한 FAQ는 본사 토큰과 ai:managePermissionFaq 가 있어야 한다. DB는 열지 않는다."""
    assert client.get("/platform/permission-faq/documents").status_code == 401
    tenant = client.get("/platform/permission-faq/documents", headers={"Authorization": token()})
    assert tenant.status_code == 403
    assert tenant.json()["code"] == "ACCESS_DENIED"
    platform = token({"context": "platform", "tenant_id": None, "permissions": []})
    denied = client.get("/platform/permission-faq/documents", headers={"Authorization": platform})
    assert denied.status_code == 403


def test_task_routes_to_menu(client: TestClient, token) -> None:
    response = client.post("/tasks", json={"message": "연차 메뉴가 어디 있나요"}, headers={'Authorization': token()})
    assert response.status_code == 200
    body = response.json()
    assert body["specialist"] == "menu"
    assert body["plan"]
    assert "메뉴" in body["output"]


def test_compliance_report(client: TestClient, token) -> None:
    response = client.post("/compliance/reports", headers={'Authorization': token()})
    assert response.status_code == 200
    items = response.json()["items"]
    assert [item["code"] for item in items] == [
        "four_insurances",
        "annual_leave_promotion",
    ]
    assert all(item["status"] == "no_data" for item in items)


def test_chat_model_requires_api_key(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("GOOGLE_API_KEY", raising=False)
    with pytest.raises(RuntimeError, match="GOOGLE_API_KEY"):
        get_chat_model()
