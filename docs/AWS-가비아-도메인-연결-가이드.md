# AWS 가비아 도메인 연결 가이드

이 문서는 도메인 이름을 AWS EC2의 공개 IP로 연결하는 절차입니다. 설명에 적는 주소는 샘플 도메인 `example.com`입니다. 집 PC의 클러스터는 인터넷에서 접속되지 않습니다. EC2 인스턴스에 붙는 퍼블릭 IPv4가 인터넷에서 80번과 443번 포트로 접속하는 주소입니다.

저장소에 설정된 도메인은 `darkhanmarie.site`입니다. 구매한 도메인이 다르면 그 이름으로 바꿉니다. 이 가이드의 `example.com`은 구매한 도메인 예시입니다. `darkhanmarie.site`를 `example.com`으로 바꾸듯이, 아래 파일의 같은 이름도 구매한 도메인으로 맞춥니다.

- `k8s/base/platform/ingress.yaml`의 호스트
- `k8s/base/platform/ingress-tenant-web.yaml`의 `*.user` 호스트
- `k8s/base/platform/config.yaml`의 `TENANT_WEB_BASE_URL`, `NAVER_REDIRECT_URI`, `GOOGLE_REDIRECT_URI`
- `.github/workflows/images.yaml`의 `build_args`
- `frontends/tenant-web/Dockerfile`과 `frontends/platform-web/Dockerfile`의 `VITE_` 기본값
- `frontends/tenant-web/src/tenantHost.js`의 `PROD_APEX` (`user.example.com`)
- `services/api-gateway/src/main/resources/application.yaml`의 허용 출처
- `services/approval-service/src/main/resources/application.yaml`의 `app.messenger.allowed-origins`

이름을 바꾼 뒤 이미지를 다시 빌드하고 Sync합니다. 가비아 DNS가 그 이름을 인스턴스 IP로 보내면, Ingress가 해당 서비스로 넘깁니다.

화면은 두 개입니다. `user.example.com`과 `<slug>.user.example.com`은 tenant-web입니다. `admin.example.com`은 platform-web입니다. API는 `api.example.com`입니다.

6장에서 이 서버에 Argo CD와 프로젝트를 올립니다. Sync는 그 Argo CD가 이 클러스터에 수행합니다. Secret 값과 이미지 빌드 순서는 [배포 가이드](배포-가이드.md)에 있습니다. 배포 가이드를 마친 뒤 이 문서에서 계속합니다. 11장부터는 S3, RDS, ECR, EKS, Ingress 로드밸런서, Route 53입니다. 개발 PC의 Postgres는 `compose.yaml`의 `groupware-postgres` 컨테이너를 그대로 씁니다.

## 비용

이 절차에서는 EC2의 인스턴스 사용 시간, 디스크, 퍼블릭 IPv4와 가비아 도메인 등록이 청구될 수 있습니다.

인스턴스 사용 시간입니다. Linux `t3.xlarge`를 켜 둔 동안 나옵니다. vCPU 4개, 메모리 16GiB입니다. Postgres, Elasticsearch, Kafka와 서비스 파드가 이 메모리 안에서 같이 뜹니다.

디스크입니다. 1장의 100GiB gp3 볼륨입니다. 인스턴스를 중지해도 용량만큼 나옵니다.

퍼블릭 IPv4입니다. 인스턴스에 연결한 탄력적 IP입니다. 연결되어 있어도 나오고, 연결하지 않고 남겨 두어도 나옵니다.

도메인 등록입니다. 가비아에서 도메인을 구매할 때 나옵니다. 등록을 유지하면 갱신 기간마다 갱신 비용이 나옵니다.

DNS 관리툴의 A 레코드와 안전잠금은 도메인 등록에 포함된 기능이라 따로 나오지 않습니다.

보안 그룹, k3s, Ingress 컨트롤러는 AWS 요금이 없습니다. 11장 이후의 S3, RDS, ECR, EKS, 네트워크 로드밸런서, Route 53 호스팅 영역은 따로 청구될 수 있습니다.

## 요금을 멈출 때

이 절의 화면은 리전이 서울일 때 보입니다.

인스턴스 사용 시간을 멈추려면 `groupware`를 중지합니다. 인스턴스 목록에서 `groupware`를 선택하고 인스턴스 상태에서 인스턴스 중지를 누릅니다.

중지는 서버를 끄는 작업입니다. 디스크와 탄력적 IP는 그대로 남습니다.

디스크 요금을 멈추려면 100GiB gp3 볼륨을 지웁니다. 인스턴스를 중지한 뒤 왼쪽 메뉴 볼륨에서 `groupware`에 붙은 그 볼륨을 선택합니다. 작업에서 볼륨 분리를 누르고, 상태가 사용 가능이 되면 작업에서 볼륨 삭제를 누릅니다.

볼륨 삭제는 디스크를 계정에서 지우는 작업입니다. 그 안의 데이터도 사라집니다. 이 볼륨은 인스턴스의 루트 디스크라서, 지우면 `groupware`는 다시 켜지지 않습니다.

퍼블릭 IPv4 요금을 멈추려면 탄력적 IP를 릴리스합니다. 왼쪽 메뉴 탄력적 IP에서 그 주소를 선택하고 작업에서 탄력적 IP 주소 연결 해제를 누릅니다. 그다음 작업에서 탄력적 IP 주소 릴리스를 누릅니다.

릴리스는 그 주소를 계정에서 놓는 작업입니다. 가비아에 넣어 둔 값과는 더 이상 같지 않습니다.

도메인 유지 요금을 멈추려면 등록한 도메인의 기간 연장을 하지 않습니다.

기간 연장을 하지 않으면 만기 뒤부터 갱신 요금이 나오지 않습니다. 만기 뒤에는 이 도메인을 쓸 수 없습니다.

## 1. EC2 인스턴스

EC2 인스턴스는 이 클러스터를 올릴 가상 서버입니다. AWS 콘솔에 로그인한 뒤 오른쪽 위의 리전을 서울로 바꿉니다. 리전은 서버가 놓이는 지역입니다. 서울이 아닌 화면에서는 방금 만든 인스턴스가 보이지 않습니다.

EC2 메뉴에서 인스턴스로 들어가 인스턴스 시작을 누릅니다. 한 화면에서 아래를 차례로 고릅니다.

이름은 `groupware`로 적습니다. 이름은 인스턴스 목록에서 이 서버를 찾는 태그입니다.

AMI는 Ubuntu Server 24.04 LTS, 64비트(x86)를 고릅니다. AMI는 인스턴스에 설치되는 운영체제입니다. 뒤에서 Kubernetes를 이 Ubuntu에 설치합니다.

인스턴스 유형은 `t3.xlarge`를 고릅니다. 이 유형은 vCPU 4개, 메모리 16GiB입니다.

키 페어가 없으면 새로 만듭니다. 이름은 `groupware-key`, 유형은 RSA, 형식은 `.pem`입니다. 키 페어는 나중에 SSH로 이 서버에 들어갈 때 쓰는 열쇠입니다. 만든 직후 브라우저가 `.pem` 파일을 한 번 받습니다. AWS는 이 파일을 다시 주지 않습니다. Git 저장소에는 넣지 않습니다.

네트워크 설정에서 편집을 누릅니다.

VPC와 서브넷은 기본값을 그대로 둡니다. VPC는 인스턴스가 들어가는 네트워크이고, 기본 서브넷은 인터넷으로 나가는 경로가 있습니다.

퍼블릭 IP 자동 할당은 활성화합니다. 이 값이 꺼져 있으면 인스턴스에 인터넷에서 접속할 주소가 생기지 않습니다.

방화벽은 보안 그룹 생성을 고르고 이름은 `groupware-sg`로 적습니다. 보안 그룹은 이 인스턴스로 들어오는 연결을 허용하는 규칙입니다. 규칙은 세 개입니다.

| 유형 | 포트 | 소스 | 이유 |
|---|---|---|---|
| SSH | 22 | 내 IP | 이 PC에서 서버에 접속합니다. 집 IP가 바뀌면 이 규칙만 고칩니다. |
| HTTP | 80 | `0.0.0.0/0` | 사이트 접속과 Let’s Encrypt 소유 확인이 이 포트로 들어옵니다. |
| HTTPS | 443 | `0.0.0.0/0` | HTTPS 접속입니다. |

스토리지는 100GiB, 유형 gp3으로 바꿉니다. 기본 8GiB나 30GiB는 서비스 이미지와 Postgres, Elasticsearch 데이터에 부족합니다.

요약에서 인스턴스 시작을 누릅니다. 인스턴스 상태가 실행 중이고 상태 검사가 통과할 때까지 기다립니다. 목록의 퍼블릭 IPv4 주소가 지금 붙은 공개 주소입니다.

인스턴스를 중지했다가 다시 시작하면 이 자동 주소는 바뀝니다. 도메인에 넣는 주소는 유지되어야 하므로 탄력적 IP로 바꿉니다.

탄력적 IP는 계정에 고정되는 공개 IPv4입니다. 왼쪽 메뉴 탄력적 IP에서 탄력적 IP 주소 할당을 누릅니다. 리전은 인스턴스와 같은 서울이고, 풀은 Amazon의 IPv4 주소 풀입니다. 할당된 주소는 아직 인스턴스에 붙어 있지 않습니다. 연결하지 않은 탄력적 IP는 요금이 나옵니다.

할당된 주소를 선택하고 작업에서 탄력적 IP 주소 연결을 누릅니다. 리소스 유형은 인스턴스, 대상은 `groupware`입니다. 연결한 뒤 인스턴스 목록으로 돌아와 퍼블릭 IPv4 주소가 방금 연결한 탄력적 IP와 같은지 확인합니다. 가비아에 넣을 값은 이 주소입니다.

## 2. 보안 그룹을 나중에 수정할 때

80, 443, 22번 규칙은 1장의 인스턴스 시작 화면에서 `groupware-sg`에 넣습니다.

빠뜨린 규칙은 인스턴스 목록에서 `groupware`를 선택하고 보안 탭의 보안 그룹을 연 뒤, 인바운드 규칙 편집에서 추가합니다. 22번은 서버 접속용이라 도메인 레코드 값과는 관계가 없습니다.

## 3. SSH로 서버에 들어가기

SSH는 집 PC에서 EC2의 Ubuntu 터미널을 여는 프로그램입니다. 이 절의 명령은 집 PC PowerShell에서, 이 저장소 폴더를 연 상태로 칩니다.

1장에서 받은 `groupware-key.pem`을 `keystore/secret/groupware-key.pem`으로 저장합니다.

`keystore/secret/`은 `.gitignore`에 있습니다. `groupware-key.pem`은 Git 저장소에 올리지 마세요.

SSH는 다른 사용자도 읽을 수 있는 열쇠 파일로는 접속을 거절합니다. 그때 나오는 문장은 `WARNING: UNPROTECTED PRIVATE KEY FILE!`입니다.

아래 명령은 폴더에서 물려받은 권한을 지우고, 현재 Windows 사용자에게 읽기 권한을 주는 작업입니다. `1 파일을 처리했으며 0 파일은 처리하지 못했습니다`는 명령이 실행됐다는 뜻입니다.

```powershell
icacls keystore\secret\groupware-key.pem /inheritance:r /grant:r "${env:USERNAME}:(R)"
```

파일에 직접 적힌 권한은 위 명령 뒤에 남습니다. `BUILTIN\Users`와 `NT AUTHORITY\Authenticated Users`의 읽기가 남아 있으면 SSH는 같은 경고를 냅니다. 아래 명령은 그 읽기 권한을 지우는 작업입니다. `Administrators`와 `SYSTEM`의 권한도 함께 지웁니다.

```powershell
icacls keystore\secret\groupware-key.pem /remove "BUILTIN\Users" "NT AUTHORITY\Authenticated Users" "BUILTIN\Administrators" "NT AUTHORITY\SYSTEM"
icacls keystore\secret\groupware-key.pem /grant:r "${env:USERNAME}:(R)"
```

아래 명령은 지금 누가 이 파일을 읽을 수 있는지 보는 작업입니다. 현재 사용자 한 줄만 `(R)`로 남아 있으면 SSH를 다시 실행합니다.

```powershell
icacls keystore\secret\groupware-key.pem
```

아래 명령은 `ubuntu` 계정으로 서버 터미널을 여는 작업입니다. `ubuntu`는 Ubuntu AMI의 기본 계정입니다. `탄력적IP`는 1장 인스턴스 목록의 퍼블릭 IPv4로 바꿉니다.

OpenSSH는 경로의 `\`를 지웁니다. `keystore\secret\groupware-key.pem`은 `keystoresecretgroupware-key.pem`이 되어 파일을 찾지 못합니다. `ssh`와 `scp`의 경로는 `/`로 적습니다.

```powershell
ssh -i keystore/secret/groupware-key.pem ubuntu@탄력적IP
```

처음 접속하면 서버 지문을 신뢰하는지 묻습니다. `yes`를 입력합니다. 프롬프트가 `ubuntu@ip-...`로 바뀌면 서버 안에 들어온 것입니다. 이 창에서 이후 치는 명령은 집 PC가 아니라 서버에서 실행됩니다. `exit`를 치면 집 PC PowerShell로 돌아옵니다.

접속이 시간 초과되면 보안 그룹의 SSH 소스가 지금 PC의 공개 IP인지 확인합니다. 집 IP가 바뀌었으면 2장대로 소스를 내 IP로 다시 저장합니다.

## 4. Kubernetes 설치

이 절의 명령은 3장에서 연 SSH 창에서 칩니다.

k3s는 서버 한 대에 Kubernetes를 설치하는 배포판입니다. 아래 명령은 k3s를 설치하고, 80번과 443번 포트를 쓰는 Traefik은 켜지 않습니다. 5장의 Ingress 컨트롤러가 그 포트를 사용합니다.

```bash
curl -sfL https://get.k3s.io | sudo sh -s - --disable traefik
```

kubeconfig는 `kubectl`이 접속할 클러스터를 적은 파일입니다. 아래 명령은 root만 읽던 그 파일을 `ubuntu` 계정으로 복사하는 작업입니다.

```bash
mkdir -p $HOME/.kube
sudo cp /etc/rancher/k3s/k3s.yaml $HOME/.kube/config
sudo chown $USER:$USER $HOME/.kube/config
echo 'export KUBECONFIG=$HOME/.kube/config' >> $HOME/.bashrc
source $HOME/.bashrc
```

아래 명령은 노드가 준비됐는지 보는 작업입니다. `STATUS`가 `Ready`이면 Kubernetes 설치가 된 것입니다.

```bash
kubectl get nodes
```

Helm은 이 서버에서 Kubernetes 차트를 설치하는 프로그램입니다. 5장 명령이 Helm을 사용합니다. 아래 명령은 Helm 3을 설치하는 작업입니다.

```bash
curl -fsSL https://raw.githubusercontent.com/helm/helm/main/scripts/get-helm-3 | sudo bash
```

## 5. Ingress 컨트롤러

NGINX Ingress Controller는 4장의 서버에 둡니다. `ingress.yaml`은 nginx 설정을 사용합니다. 이 절의 명령은 3장에서 연 SSH 창에서 칩니다.

이 장의 명령은 인스턴스의 80번과 443번에 컨트롤러를 직접 붙입니다. 네트워크 로드밸런서와 Route 53 별칭으로 연결하는 절차는 15장과 16장입니다.

아래 명령은 Helm으로 NGINX Ingress Controller를 설치하는 작업입니다. 컨트롤러가 인스턴스 네트워크에서 80번과 443번을 직접 엽니다.

```bash
helm upgrade --install ingress-nginx ingress-nginx \
  --repo https://kubernetes.github.io/ingress-nginx \
  --namespace ingress-nginx --create-namespace \
  --set controller.hostNetwork=true \
  --set controller.dnsPolicy=ClusterFirstWithHostNet \
  --set controller.service.type=ClusterIP \
  --set controller.kind=DaemonSet \
  --set controller.ingressClassResource.default=true
```

설치 확인은 컨트롤러 파드가 Running인지를 보는 작업입니다.

```bash
kubectl get pods -n ingress-nginx
```

`kubectl get ingress -n groupware groupware`는 가비아에 넣을 IP를 만들지 않습니다. 로드밸런서를 쓰지 않으면 `ADDRESS`가 비어 있어도 됩니다. 레코드 값은 1장의 퍼블릭 IPv4입니다.

## 6. 서버에 프로젝트 올리기

이 절은 이 EC2의 Kubernetes에 프로젝트를 올리고, Argo CD로 Sync할 수 있게 합니다. 공개 주소로 사이트가 열리려면 Ingress와 파드가 이 서버에 있어야 합니다.

집 PC PowerShell의 `kubectl`은 다른 클러스터를 볼 수 있습니다. 이 절의 `kubectl`과 Sync는 3장 SSH 창에서 칩니다. 그 창의 `kubectl`은 4장에서 복사한 이 서버의 kubeconfig를 봅니다.

Secret 파일은 집 PC에서 만듭니다. `groupware-infra.yaml`과 `groupware-app.yaml`의 값은 `docs/배포-가이드.md` 1장대로 채웁니다. `repo-groupware-platform.yaml`은 같은 문서 3장대로 만듭니다. 앱 이미지는 같은 문서 4장대로 GHCR에 올라가 있어야 합니다.

`groupware-infra.yaml`과 `groupware-app.yaml`은 `.gitignore`에 있습니다. `git status`에 나오면 안 됩니다.

`keystore/secret/`은 `.gitignore`에 있습니다. `repo-groupware-platform.yaml`은 Git 저장소에 올리지 마세요.

아래 명령은 서버에 받을 폴더를 만드는 작업입니다. 집 PC PowerShell에서, 저장소 폴더를 연 상태로 칩니다. `탄력적IP`는 1장의 퍼블릭 IPv4입니다.

```powershell
ssh -i keystore/secret/groupware-key.pem ubuntu@탄력적IP "mkdir -p setup"
```

아래 명령은 집 PC의 파일 다섯 개를 서버의 `setup` 폴더로 복사하는 작업입니다.

```powershell
scp -i keystore/secret/groupware-key.pem k8s/base/platform/groupware-infra.yaml k8s/base/platform/groupware-app.yaml k8s/argocd/project.yaml k8s/argocd/application.yaml keystore/secret/repo-groupware-platform.yaml ubuntu@탄력적IP:setup/
```

이후 명령은 3장의 SSH 창에서 칩니다. 프롬프트가 `ubuntu@ip-...`인지 확인합니다.

Argo CD가 없으면 Application을 등록할 수 없습니다. 아래 명령은 이 서버의 클러스터에 Argo CD를 설치하는 작업입니다.

```bash
kubectl create namespace argocd
kubectl apply -n argocd -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml
kubectl wait --namespace argocd --for=condition=Ready pod --all --timeout=300s
```

스키마 SQL은 `k8s/base` 밖에 있습니다. Argo CD 3는 Application 매니페스트의 `kustomize.buildOptions`를 받지 않습니다. 아래 명령은 ConfigMap `argocd-cm`에 그 옵션을 넣는 작업입니다.

```bash
kubectl -n argocd patch cm argocd-cm --type merge --patch '{"data":{"kustomize.buildOptions":"--load-restrictor LoadRestrictionsNone"}}'
```

아래 명령은 repo-server를 재시작해서 방금 넣은 옵션을 읽게 하는 작업입니다.

```bash
kubectl -n argocd rollout restart deploy/argocd-repo-server
kubectl -n argocd rollout status deploy/argocd-repo-server
```

저장소는 비공개입니다. 아래 명령은 복사해 둔 저장소 Secret을 적용하는 작업입니다. 이 Secret이 없으면 Sync는 `Repository not found`로 끝납니다.

```bash
kubectl apply -f setup/repo-groupware-platform.yaml
```

아래 명령은 AppProject `groupware`와 Application `groupware-platform`을 등록하는 작업입니다. Application은 `main`의 `k8s/base`를 이 클러스터에 올립니다. 자동 Sync는 없습니다.

```bash
kubectl apply -f setup/project.yaml
kubectl apply -f setup/application.yaml
```

Secret `groupware-infra`와 `groupware-app`은 Git에 없습니다. Sync는 이 Secret을 만들지 않습니다. 아래 명령은 네임스페이스 `groupware`를 만들고 두 Secret을 적용하는 작업입니다.

```bash
kubectl create namespace groupware --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -f setup/groupware-infra.yaml
kubectl apply -f setup/groupware-app.yaml
```

GHCR 패키지가 비공개이면 파드는 `ImagePullBackOff`가 됩니다. `docs/배포-가이드.md` 4장대로 패키지를 Public으로 바꾸거나, pull Secret을 이 클러스터에 만듭니다.

config-server는 [groupware-platform-config](https://github.com/ibm05-team-3/groupware-platform-config)의 `main`을 clone합니다. 그 저장소를 이 서버에서 읽을 수 있어야 합니다.

아래 명령은 Application `groupware-platform`에 Sync를 요청하는 작업입니다. 패치는 `operation.sync`만 넣고, Argo CD는 그 필드를 Sync 한 번으로 처리합니다.

```bash
kubectl patch application groupware-platform -n argocd --type merge --patch '{"operation":{"sync":{}}}'
```

Sync가 끝나면 이 서버에 Ingress `groupware`, Ingress `groupware-tenant-web`, 앱 파드가 생깁니다. 이미지가 GHCR에 없거나 이름이 다르면 파드는 `ImagePullBackOff`입니다. 스키마 Job이 실패하면 서비스 파드는 테이블이 없어 준비 상태가 되지 않습니다.

```bash
kubectl get pods -n groupware
kubectl logs -n groupware job/groupware-schema
```

## 7. 가비아 DNS

도메인 DNS는 가비아에 있습니다. 아래 주소는 샘플 도메인 `example.com`입니다. 실제 도메인도 같은 형태로 넣습니다. 레코드 타입은 A이고, 값은 1장의 탄력적 IP입니다.

추가하는 곳은 DNS 관리툴의 레코드 설정입니다. 호스트에 `user`를 넣으면 접속 이름은 `user.example.com`이 됩니다. 이 이름이 서브도메인입니다. 웹호스팅 메뉴의 서브도메인 추가는 가비아 호스팅 폴더를 만드는 기능이라 이번 연결에는 쓰지 않습니다.

안전잠금은 해제하지 않습니다. 안전잠금이 막는 DNS 호스트는 도메인 정보 변경 메뉴의 자체 네임서버 등록입니다. A 레코드의 호스트 칸과는 다른 메뉴입니다. 그 화면이 잠겨 있으면 잠금을 풀지 말고 DNS 관리툴에서 레코드를 추가합니다.

DNS 레코드 수정의 호스트 칸에는 이름만 적습니다. 화면이 `.example.com`을 붙입니다. 값/위치는 1장의 탄력적 IP입니다. TTL은 `600`입니다. A 레코드의 우선순위는 비웁니다. 루트 `example.com`은 Ingress가 쓰지 않습니다.

| 타입 | 호스트 | 값/위치 | TTL | 우선순위 |
|---|---|---|---|---|
| A | `user` | 탄력적 IP | 600 | |
| A | `*.user` | 탄력적 IP | 600 | |
| A | `admin` | 탄력적 IP | 600 | |
| A | `api` | 탄력적 IP | 600 | |
| A | `eureka` | 탄력적 IP | 600 | |
| A | `grafana` | 탄력적 IP | 600 | |
| A | `prometheus` | 탄력적 IP | 600 | |
| A | `rabbitmq` | 탄력적 IP | 600 | |

Kibana는 이 표에 없습니다. Ingress에 넣지 않아서 인터넷 주소를 만들지 않습니다.

`*.user`는 고객사 슬러그입니다. 호스트에 `acme`를 가진 테넌트는 `acme.user.example.com`으로 tenant-web에 들어갑니다. 슬러그마다 A 레코드를 추가하지 않습니다.

레코드를 저장한 뒤 반영을 기다립니다. 반영에는 시간이 걸릴 수 있습니다.

## 8. 고정 주소 인증서

이 장은 `user`, `admin`, `api`, `eureka`, `grafana`, `prometheus`, `rabbitmq` 인증서를 발급합니다. Kibana는 Ingress에 넣지 않습니다. 클러스터 안에서만 열려 있고, 인터넷 주소는 만들지 않습니다. 결과는 Secret `groupware-tls`입니다. 고객사 주소 `*.user.example.com`은 9장에서 인증서 한 장으로 발급합니다.

cert-manager가 이 서버에서 인증서를 발급합니다. `k8s/base/platform/ingress.yaml`에는 `cert-manager.io/cluster-issuer: letsencrypt-prod`와 Secret `groupware-tls`가 이미 있습니다. 그 파일에 같은 값을 다시 넣지 않습니다.

발급 전에 6장 Sync와 7장 DNS가 끝나 있어야 합니다. Let’s Encrypt는 `http://호스트/.well-known/acme-challenge/`로 이 서버의 80번에 접속합니다.

cert-manager는 저장소 매니페스트에 없습니다. 아래 명령은 이 클러스터에 한 번 설치하는 작업입니다. SSH 창에서 칩니다.

```bash
kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.21.3/cert-manager.yaml
kubectl wait --namespace cert-manager --for=condition=Ready pod --all --timeout=180s
```

발급자는 ClusterIssuer입니다. `letsencrypt-prod.yaml`은 `k8s/base`에 넣지 않습니다. Kustomize가 네임스페이스 `groupware`를 붙입니다. 집 PC에서 아래 내용을 `keystore/secret/letsencrypt-prod.yaml`로 저장합니다. `email`은 만료 알림을 받을 주소로 바꿉니다.

`keystore/secret/`은 `.gitignore`에 있습니다. `letsencrypt-prod.yaml`은 Git 저장소에 올리지 마세요.

```yaml
apiVersion: cert-manager.io/v1
kind: ClusterIssuer
metadata:
  name: letsencrypt-prod
spec:
  acme:
    server: https://acme-v02.api.letsencrypt.org/directory
    email: you@example.com
    privateKeySecretRef:
      name: letsencrypt-prod-account
    solvers:
      - http01:
          ingress:
            class: nginx
```

아래 명령은 그 파일을 서버 `setup` 폴더로 복사하는 작업입니다. 집 PC PowerShell에서 칩니다.

```powershell
scp -i keystore/secret/groupware-key.pem keystore/secret/letsencrypt-prod.yaml ubuntu@탄력적IP:setup/
```

아래 명령은 ClusterIssuer를 이 클러스터에 적용하는 작업입니다. SSH 창에서 칩니다.

```bash
kubectl apply -f setup/letsencrypt-prod.yaml
```

ClusterIssuer가 생기면 cert-manager가 6장에서 올라간 Ingress `groupware`를 보고 `Certificate` `groupware-tls`를 만듭니다. 아래 명령은 발급 상태를 보는 작업입니다.

```bash
kubectl get certificate -n groupware
kubectl describe certificate groupware-tls -n groupware
```

`READY`가 `True`이면 `https://user.example.com`, `https://admin.example.com`, `https://api.example.com`이 열립니다. `wrong status code '404'`이면 챌린지 Ingress가 이 서버가 아닌 다른 클러스터에 있습니다. 집 PC 클러스터에서 만든 `Certificate`는 공개 주소 발급에 쓰이지 않습니다.

## 9. 고객사 주소 인증서

이 장은 `*.user.example.com` 인증서 한 장을 발급해 Secret `groupware-tenant-web-tls`에 넣습니다. `https://<slug>.user.example.com`은 이 인증서를 같이 씁니다. 고객사를 만들 때마다 다시 받지 않습니다.

7장의 `*.user` A 레코드가 이 서버를 가리키고 있어야 합니다. 아래 명령은 3장 SSH 창에서 칩니다. `you@example.com`은 8장 ClusterIssuer의 `email`과 같은 주소로 바꿉니다.

```bash
sudo apt-get update
sudo apt-get install -y certbot
sudo certbot certonly --manual --preferred-challenges dns --agree-tos --email you@example.com -d "*.user.example.com"
```

certbot이 TXT 값을 출력하고 기다립니다. 7장과 같은 DNS 관리툴의 레코드 수정에서 레코드를 추가합니다. 호스트 칸에는 이름만 적습니다.

| 타입 | 호스트 | 값/위치 | TTL | 우선순위 |
|---|---|---|---|---|
| TXT | `_acme-challenge.user` | certbot이 출력한 문자열 | 600 | |

값/위치에는 그 문자열만 넣습니다. 따옴표는 붙이지 않습니다. 저장한 뒤 집 PC에서 확인합니다.

```powershell
nslookup -type=TXT _acme-challenge.user.example.com 8.8.8.8
```

응답에 certbot이 출력한 문자열이 보이면 SSH 창에서 Enter를 누릅니다. 그 전에 누르면 발급이 실패합니다. 인증서 파일은 서버의 이 경로에 생깁니다.

```text
/etc/letsencrypt/live/user.example.com/fullchain.pem
/etc/letsencrypt/live/user.example.com/privkey.pem
```

구매한 도메인이 다르면 경로의 `user.example.com`도 그 이름으로 바뀝니다. certbot이 끝에 출력하는 저장 경로를 씁니다.

Let’s Encrypt 파일은 root만 읽습니다. `ubuntu` 계정으로 복사한 뒤 Secret을 만들고, 복사본은 지웁니다.

```bash
sudo cp -L /etc/letsencrypt/live/user.example.com/fullchain.pem /tmp/fullchain.pem
sudo cp -L /etc/letsencrypt/live/user.example.com/privkey.pem /tmp/privkey.pem
sudo chown $USER:$USER /tmp/fullchain.pem /tmp/privkey.pem
kubectl create secret tls groupware-tenant-web-tls -n groupware --cert=/tmp/fullchain.pem --key=/tmp/privkey.pem
rm /tmp/fullchain.pem /tmp/privkey.pem
```

이 Secret은 Git에 올리지 않습니다. Ingress `groupware-tenant-web`이 이 Secret을 읽습니다. 발급이 끝나면 가비아의 TXT 레코드는 지웁니다.

브라우저에서 `https://acme.user.example.com`을 엽니다. 자물쇠가 보이면 인증서가 적용된 것입니다. 이 주소는 tenant-web으로 들어갑니다. 실제 고객사 주소는 `https://<slug>.user.example.com`입니다.

인증서 유효 기간은 90일입니다. cert-manager는 이 Secret을 갱신하지 않습니다. 만료 전에 같은 certbot 명령을 다시 실행하고, TXT 레코드는 새로 출력된 값으로 다시 만듭니다. 발급이 끝나면 Secret을 교체합니다.

```bash
sudo cp -L /etc/letsencrypt/live/user.example.com/fullchain.pem /tmp/fullchain.pem
sudo cp -L /etc/letsencrypt/live/user.example.com/privkey.pem /tmp/privkey.pem
sudo chown $USER:$USER /tmp/fullchain.pem /tmp/privkey.pem
kubectl create secret tls groupware-tenant-web-tls -n groupware --cert=/tmp/fullchain.pem --key=/tmp/privkey.pem --dry-run=client -o yaml | kubectl apply -f -
rm /tmp/fullchain.pem /tmp/privkey.pem
```

## 10. 확인

아래 주소는 샘플 도메인 `example.com`입니다. 실제 이름은 `k8s/base/platform/ingress.yaml`과 `ingress-tenant-web.yaml`의 `host`와 같습니다.

아래 명령어는 `nslookup`으로 도메인 이름이 어떤 주소로 응답하는지 조회하는 작업입니다.

```powershell
nslookup user.example.com
nslookup admin.example.com
nslookup api.example.com
```

응답의 Address가 1장의 탄력적 IP와 같으면 브라우저에서 `http://user.example.com`, `http://admin.example.com`, `http://api.example.com`을 엽니다. 6장 Sync로 이 서버에 Ingress와 파드가 올라가 있어야 페이지가 나옵니다.

고객사 주소는 `https://<slug>.user.example.com`입니다. `<slug>`는 테넌트의 slug입니다. 8장을 끝내면 `user`, `admin`, `api`의 HTTPS가 열리고, 9장을 끝내면 고객사 주소의 HTTPS가 열립니다.

구매한 도메인으로 맞출 파일은 문서 앞의 목록과 같습니다. 이름을 바꾼 뒤 이미지를 다시 빌드하고 Sync합니다.

## 11. S3

직원 사진과 결재 첨부는 버킷 하나를 같이 씁니다. 객체 키는 서버가 만듭니다.

| 용도 | 키 |
|---|---|
| 직원 사진 | `{테넌트 UUID}/profile/{UUID}.{확장자}` |
| 결재 첨부 | `{테넌트 UUID}/approvals/{문서 ID}/{UUID}{확장자}` |

S3 콘솔에서 버킷을 만듭니다. 리전은 서울이고, 퍼블릭 액세스는 모두 차단합니다. 버킷 이름은 `groupware-app.yaml`의 `S3_BUCKET`에 넣습니다.

IAM 사용자를 만들고 액세스 키를 발급합니다. 권한은 그 버킷만 다룹니다. `버킷이름`은 방금 만든 이름으로 바꿉니다.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["s3:ListBucket"],
      "Resource": "arn:aws:s3:::버킷이름"
    },
    {
      "Effect": "Allow",
      "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::버킷이름/*"
    }
  ]
}
```

`groupware-app.yaml`에 넣습니다. AWS S3이면 `S3_ENDPOINT`는 비웁니다.

| 키 | 값 |
|---|---|
| `S3_BUCKET` | 버킷 이름 |
| `S3_REGION` | `ap-northeast-2` |
| `S3_ENDPOINT` | 빈 문자열 |
| `S3_ACCESS_KEY` | 액세스 키 |
| `S3_SECRET_KEY` | 시크릿 키 |

배포 가이드 2장대로 Secret을 다시 적용하고, `hr-service`와 `approval-service` 파드를 지웁니다. `S3_BUCKET`이 비어 있으면 hr-service는 사진을 파드 디스크에 저장합니다. 파드를 다시 만들면 그 파일은 사라집니다.

## 12. RDS

배포 데이터베이스는 RDS PostgreSQL 17 인스턴스 하나입니다. 그 안에 데이터베이스 6개를 둡니다. 스키마 Job이 데이터베이스와 테이블, `ai_service`의 `vector` 확장을 만듭니다. 콘솔에서 데이터베이스 6개를 미리 만들 필요는 없습니다.

| 데이터베이스 |
|---|
| `user_service` |
| `hr_service` |
| `attendance_service` |
| `payroll_service` |
| `approval_service` |
| `ai_service` |

RDS 콘솔에서 데이터베이스를 만듭니다.

- 엔진은 PostgreSQL 17입니다.
- 템플릿은 개발/테스트로 시작해도 됩니다. 서비스 6개가 커넥션 풀을 열므로 인스턴스 클래스는 `db.t3.small` 이상으로 잡습니다.
- 마스터 사용자 이름은 `groupware-infra.yaml`의 `postgres-user`와 같게 둡니다. 배포 가이드의 기본값은 `postgres`입니다.
- 마스터 암호는 `postgres-password`와 같게 둡니다.
- 스토리지는 gp3입니다. 자동 백업은 켜 둡니다.
- VPC는 EC2 또는 EKS 노드와 같은 VPC입니다. 퍼블릭 액세스는 끄고, 초기 데이터베이스 이름은 기본값 `postgres`로 둡니다.
- 보안 그룹 인바운드는 5432입니다. 소스는 EC2라면 `groupware-sg`, EKS라면 노드 보안 그룹입니다.

인스턴스가 Available이 되면 엔드포인트 호스트 이름을 복사합니다. 포트는 5432입니다.

`groupware-infra.yaml`을 바꿉니다.

```yaml
postgres-host: "엔드포인트호스트"
postgres-user: "postgres"
postgres-password: "마스터암호"
postgres-sslmode: "require"
```

Secret을 다시 적용합니다.

```powershell
kubectl apply -f k8s\base\platform\groupware-infra.yaml
```

Argo CD Application의 `spec.source.path`를 `k8s/overlays/aws`로 바꿉니다. 이 overlay는 클러스터 안 Postgres StatefulSet을 만들지 않습니다. 접속은 위의 `postgres-host`만 봅니다.

```powershell
kubectl apply -f k8s\argocd\application.yaml
```

`k8s/argocd/application.yaml`을 고친 뒤에 위 명령을 실행합니다. 그다음 배포 가이드 5장대로 Sync합니다. Sync의 Job `groupware-schema`가 RDS에 데이터베이스와 테이블을 만듭니다.

`vector` 생성이 권한 오류로 실패하면, 파라미터 그룹의 `shared_preload_libraries`에 `vector`를 넣고 RDS를 재시작한 뒤 Sync합니다.

로컬 `compose.yaml` 데이터는 RDS로 복사되지 않습니다. 배포 데이터베이스는 스키마 Job이 빈 상태로 만듭니다.

첫 본사 관리자 SQL은 배포 가이드 6장과 같습니다. 접속만 RDS로 합니다. 암호는 프롬프트에 입력합니다.

```powershell
kubectl run psql --rm -it --restart=Never -n groupware --image=postgres:17.11-alpine -- psql "host=엔드포인트호스트 port=5432 dbname=user_service user=postgres sslmode=require"
```

## 13. ECR

저장소의 기본 이미지 주소는 `ghcr.io/ibm05-team-3/<서비스>:latest`입니다. GHCR를 계속 써도 배포는 됩니다. ECR로 바꿀 때 이 절을 따릅니다.

ECR에 리포지토리 11개를 만듭니다. 리전은 서울이고, 이름은 서비스 이름과 같습니다.

`eureka-server`, `config-server`, `api-gateway`, `user-service`, `hr-service`, `attendance-service`, `payroll-service`, `approval-service`, `ai-service`, `tenant-web`, `platform-web`

`k8s/base/kustomization.yaml`의 `images.name`과 `.github/workflows/images.yaml`의 레지스트리를 `ghcr.io/ibm05-team-3`에서 `<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com`으로 바꿉니다. 화면 이미지의 `VITE_` build-args는 그대로 둡니다.

EKS 노드 역할에는 `AmazonEC2ContainerRegistryReadOnly`를 붙입니다. 노드가 ECR에서 이미지를 받습니다.

EC2의 k3s에서 ECR을 쓸 때는 노드에 pull Secret이 필요합니다. `aws ecr get-login-password` 토큰은 12시간 뒤에 만료됩니다. 만료되면 파드가 `ImagePullBackOff`가 되므로 Secret을 다시 만듭니다.

```powershell
aws ecr get-login-password --region ap-northeast-2 | kubectl create secret docker-registry ecr-pull -n groupware --docker-server=<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com --docker-username=AWS --docker-password-stdin
```

## 14. EKS

EKS 클러스터와 노드 그룹을 서울에 만듭니다. 노드 VPC는 12장 RDS와 같습니다. RDS 보안 그룹은 이 노드 보안 그룹의 5432를 허용합니다.

Postgres를 RDS로 빼도 Elasticsearch와 Kafka는 노드 메모리를 씁니다. 노드 메모리는 1장 EC2 `t3.xlarge`의 16GiB를 기준으로 잡습니다.

kubeconfig를 현재 창에 연결합니다. `<클러스터이름>`은 EKS 이름입니다.

```powershell
aws eks update-kubeconfig --region ap-northeast-2 --name <클러스터이름>
```

이후 `kubectl`과 Helm, Argo CD 설치, Secret 적용, Sync는 배포 가이드와 같습니다. Application `path`는 `k8s/overlays/aws`입니다.

인증서 발급은 8장과 9장을 따릅니다. 8장의 HTTP 확인은 15장 로드밸런서의 80번으로 들어옵니다. 9장의 TXT는 16장 Route 53에 만듭니다.

## 15. Ingress 로드밸런서

Ingress 리소스는 `ingress.yaml`과 `ingress-tenant-web.yaml` 그대로입니다. 앞에 인터넷 네트워크 로드밸런서를 둡니다. Route 53 레코드 값은 이 로드밸런서입니다.

### EKS

EKS kubeconfig를 보는 창에서 NGINX Ingress Controller를 설치합니다. 값 파일은 컨트롤러 Service를 `LoadBalancer`로 만들고, AWS에 네트워크 로드밸런서를 요청합니다.

```powershell
helm upgrade --install ingress-nginx ingress-nginx --repo https://kubernetes.github.io/ingress-nginx --namespace ingress-nginx --create-namespace --values k8s\overlays\aws\ingress-nginx-values.yaml
```

주소를 확인합니다. `EXTERNAL-IP`에 `elb.ap-northeast-2.amazonaws.com` 호스트가 보이면 로드밸런서가 만들어진 것입니다.

```powershell
kubectl get svc -n ingress-nginx ingress-nginx-controller
```

`EXTERNAL-IP`가 `<pending>`이면 클러스터가 AWS 로드밸런서를 만들지 못한 상태입니다. 노드 역할과 서브넷 태그를 확인한 뒤 서비스를 다시 봅니다.

노드 보안 그룹은 이 로드밸런서에서 80번과 443번을 받아야 합니다. Let’s Encrypt의 HTTP 확인도 80번을 씁니다.

### EC2 한 대에 먼저 두는 경우

k3s만 있는 EC2에서는 Service 타입 `LoadBalancer`가 주소를 만들지 않습니다. EC2 콘솔에서 네트워크 로드밸런서를 직접 만듭니다.

- 스킴은 인터넷 경계, VPC와 퍼블릭 서브넷은 `groupware` 인스턴스와 같습니다.
- 리스너는 TCP 80과 TCP 443입니다.
- 타깃 유형은 인스턴스입니다. 80번 타깃 그룹과 443번 타깃 그룹에 `groupware` 인스턴스를 넣습니다. 헬스 체크는 TCP입니다.
- 인스턴스 보안 그룹 `groupware-sg`는 80번과 443번이 이미 열려 있습니다.

NGINX는 5장대로 인스턴스 80번과 443번에 붙어 있습니다. 로드밸런서 타깃이 그 포트입니다.

## 16. Route 53

퍼블릭 호스팅 영역을 만듭니다. 도메인 이름은 `darkhanmarie.site`입니다. 구매한 도메인이 다르면 그 이름으로 바꿉니다. 영역이 만들어지면 `NS` 레코드에 네임서버 4개가 있습니다. 가비아 도메인의 네임서버를 이 4개로 바꿉니다. 바꾼 뒤부터 조회가 Route 53으로 옵니다.

레코드는 A, 별칭은 켜고, 라우팅은 단순입니다. 별칭 대상은 15장에서 만든 네트워크 로드밸런서이고, 리전은 서울입니다. 로드밸런서 주소가 바뀌어도 별칭은 따라갑니다.

| 레코드 이름 | 접속 주소 |
|---|---|
| `user` | `user.darkhanmarie.site` |
| `*.user` | `<슬러그>.user.darkhanmarie.site` |
| `admin` | `admin.darkhanmarie.site` |
| `api` | `api.darkhanmarie.site` |
| `eureka` | `eureka.darkhanmarie.site` |
| `grafana` | `grafana.darkhanmarie.site` |
| `prometheus` | `prometheus.darkhanmarie.site` |
| `rabbitmq` | `rabbitmq.darkhanmarie.site` |

루트 `darkhanmarie.site` 레코드는 만들지 않습니다. 고객사 주소는 `*.user` 하나면 됩니다.

확인은 집 PC에서 합니다. 응답 주소가 로드밸런서이면 됩니다.

```powershell
nslookup user.darkhanmarie.site 8.8.8.8
```

고객사 인증서를 발급할 때는 TXT 레코드를 하나 추가합니다. 이름은 `_acme-challenge.user`이고, 값은 certbot이 출력한 문자열입니다. 발급이 끝나면 그 TXT는 지웁니다. 절차의 나머지는 9장입니다.
