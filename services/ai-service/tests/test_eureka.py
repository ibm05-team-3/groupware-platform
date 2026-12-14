"""[서비스 등록] 빈 설정·명시 포트/호스트·실패 후 기동·Python 3.14 실제 라이브러리 시작/해제."""

from unittest.mock import AsyncMock

import pytest

from app.config import Settings
from app import eureka


@pytest.fixture(autouse=True)
def isolated_eureka_environment(monkeypatch):
    """각 테스트에서 실행 셸의 등록 설정을 지우고 테스트가 필요한 값만 지정한다."""
    for name in ('EUREKA_SERVER_URL', 'EUREKA_INSTANCE_HOST', 'EUREKA_INSTANCE_PORT'):
        monkeypatch.delenv(name, raising=False)


async def test_empty_configuration_never_creates_client(monkeypatch):
    def forbidden(**kwargs): pytest.fail('빈 설정에서 Eureka 등록 금지')
    monkeypatch.setattr(eureka, 'EurekaClient', forbidden)
    assert await eureka.register(Settings(_env_file=None)) is None


async def test_registration_arguments_and_stop(monkeypatch):
    calls = []
    client = AsyncMock()
    def factory(**kwargs): calls.append(kwargs); return client
    monkeypatch.setattr(eureka, 'EurekaClient', factory)
    registration = await eureka.register(Settings(_env_file=None, eureka_server_url='http://localhost:8761/eureka/',
        eureka_instance_host='ai-service', eureka_instance_port=8123))
    assert calls[0]['app_name'] == 'ai-service' and calls[0]['instance_port'] == 8123
    assert calls[0]['instance_host'] == 'ai-service' and calls[0]['health_check_url'] == '/health'
    assert calls[0]['should_discover'] is False and 'renewal_interval_in_secs' not in calls[0]
    client.start.assert_awaited_once()
    await registration.close()
    client.stop.assert_awaited_once()


async def test_failure_warns_once_without_address_or_exception(monkeypatch, caplog):
    client = AsyncMock()
    client.start.side_effect = RuntimeError('PRIVATE_EUREKA_ERROR')
    client.stop.side_effect = RuntimeError('PRIVATE_EUREKA_ERROR')
    monkeypatch.setattr(eureka, 'EurekaClient', lambda **kwargs: client)
    registration = await eureka.register(Settings(_env_file=None, eureka_server_url='http://private.invalid/'))
    assert registration is not None
    await registration.close()
    assert caplog.text.count('EUREKA_REGISTRATION_UNAVAILABLE') == 1
    assert 'PRIVATE_EUREKA_ERROR' not in caplog.text and 'private.invalid' not in caplog.text


def test_uvicorn_port_and_empty_override(monkeypatch):
    monkeypatch.setattr('sys.argv', ['uvicorn', 'app.main:app', '--port', '8112'])
    assert eureka.runtime_port(Settings(_env_file=None, eureka_instance_port='')) == 8112
    assert eureka.runtime_port(Settings(_env_file=None, eureka_instance_port=8113)) == 8113


async def test_real_library_start_stop_python314(monkeypatch):
    """설치한 실제 EurekaClient의 등록 본문/타이머/해제를 실행한다. 네트워크 함수만 대체한다."""
    import py_eureka_client.eureka_client as library
    register, cancel = AsyncMock(), AsyncMock()
    monkeypatch.setattr(library, '_register', register)
    monkeypatch.setattr(library, 'cancel', cancel)
    registration = await eureka.register(Settings(_env_file=None, eureka_server_url='http://localhost:8761/eureka/',
                                                  eureka_instance_host='localhost', eureka_instance_port=8100))
    assert register.await_count == 1
    instance = register.await_args.args[1]
    assert instance['app'] == 'AI-SERVICE' and instance['healthCheckUrl'] == 'http://localhost:8100/health'
    assert instance['leaseInfo']['renewalIntervalInSecs'] == 30
    await registration.close()
    assert cancel.await_count == 1


def test_application_starts_when_registration_fails(monkeypatch, caplog):
    from fastapi.testclient import TestClient
    from app.main import create_app
    monkeypatch.setenv('EUREKA_SERVER_URL', 'http://private.invalid/eureka/')
    def fail(**kwargs): raise RuntimeError('PRIVATE_REGISTRATION_ERROR')
    monkeypatch.setattr(eureka, 'EurekaClient', fail)
    with TestClient(create_app()) as client:
        assert client.get('/health').json() == {'status': 'ok'}
    assert caplog.text.count('EUREKA_REGISTRATION_UNAVAILABLE') == 1
    assert 'private.invalid' not in caplog.text and 'PRIVATE_REGISTRATION_ERROR' not in caplog.text
