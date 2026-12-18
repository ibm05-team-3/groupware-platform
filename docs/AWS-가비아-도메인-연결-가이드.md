# AWS 가비아 도메인 연결 가이드

이 문서는 EKS 클러스터에 프로젝트를 올리고, 도메인 이름을 그 Ingress 로드밸런서로 연결하는 절차입니다. 주소는 `darkhanmarie.site`를 씁니다. 구매한 도메인이 다르면 이 문서의 `darkhanmarie.site`를 구매한 도메인으로 바꿉니다. Kubernetes는 EKS가 만듭니다. 집 PC에서 `kubectl`로 그 클러스터에 접속합니다.

저장소에 설정된 도메인은 `darkhanmarie.site`입니다. 아래 파일의 같은 이름도 구매한 도메인으로 바꿉니다.

- `k8s/base/platform/ingress.yaml`의 호스트
- `k8s/base/platform/ingress-tenant-web.yaml`의 `*.user` 호스트
- `k8s/base/platform/config.yaml`의 `TENANT_WEB_BASE_URL`, `NAVER_REDIRECT_URI`, `GOOGLE_REDIRECT_URI`
- `.github/workflows/images.yaml`의 `build_args`
- `frontends/tenant-web/Dockerfile`과 `frontends/platform-web/Dockerfile`의 `VITE_` 기본값
- `frontends/tenant-web/src/tenantHost.js`의 `PROD_APEX` (`user.darkhanmarie.site`)
- `services/api-gateway/src/main/resources/application.yaml`의 허용 출처
- `services/approval-service/src/main/resources/application.yaml`의 `app.messenger.allowed-origins`

이름을 바꾼 뒤 이미지를 다시 빌드하고 Sync합니다. `PROD_APEX`는 화면 이미지에 들어가므로 tenant-web을 다시 빌드합니다. Route 53이 그 이름을 로드밸런서로 보내면, Ingress가 해당 서비스로 넘깁니다.

## 비용

이 절차에서는 EKS 제어 평면, 노드, 노드 디스크, Redis·RabbitMQ·Kafka·Grafana 디스크, 네트워크 로드밸런서, Route 53 호스팅 영역, 가비아 도메인 등록이 청구될 수 있습니다. 4장의 S3, 5장의 RDS, 7장의 ECR은 따로 청구됩니다.

제어 평면은 클러스터를 켜 둔 동안 나옵니다. 노드는 `t3.xlarge` 한 대입니다. vCPU 4개, 메모리 16GiB입니다. Kafka와 서비스 파드가 이 메모리 안에서 같이 뜹니다. Postgres는 이 노드에 두지 않고 5장 RDS를 씁니다.

디스크는 노드의 100GiB gp3입니다. Sync 뒤에 Redis 1Gi, RabbitMQ 1Gi, Kafka 5Gi, Grafana 1Gi gp3도 생깁니다. 노드를 지워도 볼륨이 남으면 용량만큼 나옵니다.

로드밸런서는 2장 Ingress 컨트롤러가 만드는 네트워크 로드밸런서입니다. Route 53은 호스팅 영역 요금이 나옵니다. 도메인은 가비아 등록 비용이고, 등록을 유지하면 갱신 기간마다 갱신 비용이 나옵니다.

## 요금을 멈출 때

이 절의 화면은 리전이 서울일 때 보입니다.

노드 요금을 멈추려면 EKS 노드 그룹 `groupware`를 삭제합니다. 제어 평면 요금을 멈추려면 클러스터 `groupware`를 삭제합니다. 클러스터를 지우기 전에 2장 컨트롤러를 지우면 네트워크 로드밸런서도 같이 지워집니다. 클러스터만 지운 뒤 로드밸런서가 남아 있으면 EC2 로드밸런서 목록에서 그 네트워크 로드밸런서를 삭제합니다.

노드의 100GiB gp3와 Redis, RabbitMQ, Kafka, Grafana가 만든 gp3 볼륨이 EC2 볼륨에 남아 있으면 삭제합니다. 볼륨을 지우면 그 안의 데이터도 사라집니다.

Route 53 요금을 멈추려면 호스팅 영역 `darkhanmarie.site`의 레코드를 지운 뒤 호스팅 영역을 삭제합니다. `NS`와 `SOA`는 영역을 지울 때 같이 사라집니다. 도메인 유지 요금을 멈추려면 가비아에서 등록한 도메인의 기간 연장을 하지 않습니다. 만기 뒤에는 이 도메인을 쓸 수 없습니다.

4장 S3 요금을 멈추려면 버킷을 비운 뒤 삭제합니다. S3 콘솔에서 버킷의 비우기를 실행하고, 비우기가 끝나면 버킷을 삭제합니다. 버킷을 지우면 직원 사진과 결재 첨부도 사라집니다.

5장 RDS 요금을 멈추려면 DB 인스턴스를 삭제합니다. 삭제 화면에서 최종 스냅샷 만들기를 끕니다. 자동 백업이 남아 있으면 RDS 자동 백업 목록에서 그 백업도 삭제합니다. 인스턴스를 지우면 데이터베이스 6개의 데이터도 사라집니다.

7장 ECR 요금을 멈추려면 프라이빗 리포지토리 11개를 삭제합니다. 이름은 `eureka-server`, `config-server`, `api-gateway`, `user-service`, `hr-service`, `attendance-service`, `payroll-service`, `approval-service`, `ai-service`, `tenant-web`, `platform-web`입니다. 리포지토리를 지우면 그 안의 이미지도 사라집니다.

## 1. EKS 클러스터

#### 1-1. 리전 설정
EKS가 Kubernetes 제어 평면을 만듭니다. EKS Auto Mode는 끄고, 이 절에서 만든 IAM 역할로 클러스터와 노드 그룹을 구성합니다. AWS 콘솔에 로그인한 뒤 오른쪽 위의 리전을 서울로 바꿉니다. 서울이 아닌 화면에서는 방금 만든 클러스터가 보이지 않습니다.

#### 1-2. EKS 사용자 역할 만들기
IAM에서 역할 세 개를 만든 뒤에 EKS 클러스터를 만듭니다. 클러스터 역할과 노드 역할은 서로 다른 역할입니다.

클러스터 역할 이름은 `groupware-eks-cluster`입니다. 신뢰할 수 있는 엔터티는 AWS 서비스이고, 사용 사례는 EKS의 `EKS - Cluster`입니다. 권한 정책은 `AmazonEKSClusterPolicy`입니다. 사용 사례를 고르면 이 정책이 붙어 있습니다.

노드 역할 이름은 `groupware-eks-node`입니다. 신뢰할 수 있는 엔터티는 AWS 서비스이고, 사용 사례는 `EC2`입니다. 권한 정책 세 개를 붙입니다. `AmazonEKSWorkerNodePolicy`, `AmazonEKS_CNI_Policy`, `AmazonEC2ContainerRegistryReadOnly`입니다.

EBS CSI 역할 이름은 `groupware-eks-ebs`입니다. 신뢰할 수 있는 엔터티는 AWS 서비스이고, 사용 사례는 EKS의 `EKS - Pod Identity`입니다. 권한 정책은 `AmazonEBSCSIDriverPolicy`입니다. Redis, RabbitMQ, Kafka, Grafana 디스크가 이 역할을 씁니다.

#### 1-3. EKS 클러스터 추가하기
EKS 메뉴에서 `클러스터 생성하기`를 누릅니다. 구성 옵션은 `사용자 지정 구성`입니다. `EKS 자율 모드`는 끕니다. 이름은 `groupware`입니다. 클러스터 IAM 역할은 `groupware-eks-cluster`입니다.
`Kubernetes 버전 설정`은 콘솔이 보여주는 기본 버전입니다. 지원 유형이 보이면 표준 지원을 고릅니다. `클러스터 액세스`에서는 `클러스터 관리자 액세스 허용`합니다. `클러스터 인증 모드`는 콘솔 기본값으로 둡니다.
`다음` 버튼을 누릅니다.

`네트워킹 지정`에서 VPC는 `기본값`입니다. `서브넷`은 기본 VPC의 서브넷 가운데 두 개 이상을 고릅니다. `클러스터 엔드포인트 액세스`는 `퍼블릭 및 프라이빗`으로 둡니다. (집 PC의 `kubectl`이 이 주소로 접속합니다.) `다음` 버튼을 누릅니다.

`관찰성 구성` 화면의 `지표`와 `컨트롤 플레인 로그`는 끈 채로 둡니다. `다음` 버튼을 누릅니다.
추가 기능은 이미 선택된 Amazon VPC CNI, CoreDNS, kube-proxy를 유지합니다. `다음` 버튼을 누릅니다.
버전도 유지합니다.  `다음` 버튼을 누릅니다.

`생성`을 누르면 상태가 Active가 될 때까지 기다립니다.
선택한 추가 기능 설정 구성는 그대로 갑니다.
검토 및 생성에서 생성 버튼을 누릅니다.

#### 1-4. 노드 그룹 만들기
클러스터 상태가 Active가 되면 노드 그룹을 만듭니다. `컴퓨팅`에서 `노드 그룹 추가`를 누릅니다. 이름은 `groupware`입니다. 노드 IAM 역할은 `groupware-eks-node`입니다. `다음` 버튼을 누릅니다.

`노드 그룹 컴퓨팅 구성`에서 `인스턴스 유형`은 `t3.xlarge`입니다. 디스크는 100GiB gp3입니다. 원하는 크기 1, 최소 크기 1, 최대 크기 2입니다. `다음` 버튼을 누릅니다.

네트워킹 지정 단계에는 보안 그룹 항목이 없습니다. 서브넷은 기본 VPC의 퍼블릭 서브넷을 유지합니다.  `다음` 버튼을 누릅니다.

EKS가 클러스터 보안 그룹을 노드에 붙입니다.

#### 1-5. EBS 드라이버 설정하기
노드 그룹이 Active이면 EBS CSI 드라이버를 설치합니다. 1장의 100GiB는 노드 루트 디스크이고, 이 데이터 디스크와는 별도입니다.

EKS 클러스터 `groupware`의 추가 기능에 `Amazon EBS CSI 드라이버`가 없다면 추가 기능 가져오기 버튼을 누르고 `AWS 추가 기능`섹션에 `Amazon EBS CSI 드라이버`를 체크하고 다음 버튼을 누릅니다.

IAM 역할은 `groupware-eks-ebs`를 고릅니다. 추가 기능 엑세스에 EKS Pod Identity 버튼이 없으면 `Amazon EKS Pod Identity 에이전트` 추가 기능도 추가합니다. 추가 기능 상태가 Active인 뒤에 7장 뒤의 Sync를 합니다. Sync가 StorageClass `gp3`를 만듭니다.

## 2. Ingress 컨트롤러

#### 2-1. 집 PC AWS CLI 설정하기
노드 그룹이 Active이면 집 PC에서 이 클러스터를 봅니다. 아래 명령은 집 PC PowerShell에서, 저장소 폴더를 연 상태로 칩니다. `kubectl version --client`와 `helm version`이 버전을 출력하면 됩니다. Helm이 없으면 `winget install Helm.Helm`으로 설치한 뒤 새 PowerShell을 엽니다. AWS CLI가 없으면 `winget install Amazon.AWSCLI`로 설치한 뒤 새 PowerShell을 엽니다.

집 PC의 AWS CLI는 콘솔에 로그인하는 IAM 사용자의 액세스 키를 씁니다. 루트 계정 키와 4장 사용자 `groupware-s3`의 키는 넣지 않습니다. IAM 사용자 페이지의 보안 자격 증명에서 액세스 키를 만듭니다. 사용 사례는 Command Line Interface (CLI)입니다. 비밀 액세스 키는 이 화면에서만 보입니다.

```powershell
aws configure
```

묻는 값에 이렇게 입력합니다.

| 질문 | 값 |
|---|---|
| AWS Access Key ID | 방금 만든 액세스 키 ID |
| AWS Secret Access Key | 그 키의 비밀 액세스 키 |
| Default region name | `ap-northeast-2` |
| Default output format | `json` |

키는 `%USERPROFILE%\.aws\credentials`에 저장됩니다. Git 저장소에 올리지 않습니다.

```powershell
aws sts get-caller-identity
```

`Arn`이 그 IAM 사용자이면 다음 명령을 실행합니다. 다른 계정이면 `aws configure`를 다시 실행합니다.

#### 2-2. PC의 kubeconfig를 EKS 클러스터 `groupware`로 맞추기
아래 명령은 집 PC의 kubeconfig를 EKS 클러스터 `groupware`로 맞춥니다.

```powershell
aws eks update-kubeconfig --region ap-northeast-2 --name groupware
kubectl get nodes
```

`STATUS`가 `Ready`이면 이후 `kubectl`과 Helm은 이 클러스터를 봅니다. 다른 클러스터의 kubeconfig가 남아 있으면 위 명령을 다시 실행합니다.

#### 2-3. NGINX Ingress Controller 를 EKS 클러스터에 두기
NGINX Ingress Controller를 EKS 클러스터에 둡니다. `ingress.yaml`은 nginx 설정을 사용합니다. 이 절의 명령은 집 PC PowerShell에서 칩니다.

값 파일은 컨트롤러 Service를 로드밸런서로 만들고, AWS에 인터넷 네트워크 로드밸런서를 요청합니다.

```powershell
helm upgrade --install ingress-nginx ingress-nginx --repo https://kubernetes.github.io/ingress-nginx --namespace ingress-nginx --create-namespace --values k8s\overlays\aws\ingress-nginx-values.yaml
kubectl get pods -n ingress-nginx
kubectl get svc -n ingress-nginx ingress-nginx-controller
```

파드가 Running이고 `EXTERNAL-IP`에 `elb.ap-northeast-2.amazonaws.com` 호스트가 보이면 로드밸런서가 만들어진 것입니다. 3장 Route 53 별칭의 대상은 이 로드밸런서입니다.

`EXTERNAL-IP`가 `<pending>`이면 노드 역할과 퍼블릭 서브넷을 확인한 뒤 서비스를 다시 봅니다.

## 3. Route 53

퍼블릭 호스팅 영역을 만듭니다. 도메인 이름은 `darkhanmarie.site`입니다. 구매한 도메인이 다르면 그 이름으로 바꿉니다. 영역이 만들어지면 `NS` 레코드에 네임서버 4개가 있습니다. 가비아 도메인의 네임서버를 이 4개로 바꿉니다. 바꾼 뒤부터 조회가 Route 53으로 옵니다.

아래 표는 이 호스팅 영역에 만들 A 레코드입니다. Route 53에서 호스팅 영역 `darkhanmarie.site`를 연 다음 레코드를 생성합니다. 레코드 이름에는 표의 왼쪽 칸만 넣습니다. 오른쪽 칸은 그 레코드로 열리는 주소라서, 입력란에 넣지 않습니다. 가비아 DNS에는 이 레코드를 만들지 않습니다.

레코드 유형은 A, 별칭은 켜고, 라우팅은 단순입니다. 별칭을 켜면 엔드포인트 칸이 나옵니다. 엔드포인트는 `Network Load Balancer에 대한 별칭`을 고릅니다. 리전은 서울입니다. 로드밸런서는 2장 Ingress 컨트롤러가 만든 네트워크 로드밸런서입니다. 목록에서 `kubectl get svc -n ingress-nginx ingress-nginx-controller`의 `EXTERNAL-IP`와 같은 `elb.ap-northeast-2.amazonaws.com` 호스트를 고릅니다. 로드밸런서 주소가 바뀌어도 별칭은 따라갑니다. 표의 이름마다 레코드를 하나씩 만듭니다.

| 레코드 유형 | 레코드 이름 | 접속 주소 |
|---|---|---|
| A | `user` | `user.darkhanmarie.site` |
| A | `*.user` | `<슬러그>.user.darkhanmarie.site` |
| A | `admin` | `admin.darkhanmarie.site` |
| A | `api` | `api.darkhanmarie.site` |
| A | `eureka` | `eureka.darkhanmarie.site` |
| A | `grafana` | `grafana.darkhanmarie.site` |
| A | `prometheus` | `prometheus.darkhanmarie.site` |
| A | `rabbitmq` | `rabbitmq.darkhanmarie.site` |

루트 `darkhanmarie.site` 레코드는 만들지 않습니다. 고객사 주소는 `*.user` 하나면 됩니다. 호스트에 `acme`를 가진 테넌트는 `acme.user.darkhanmarie.site`로 tenant-web에 들어갑니다.

DNS가 퍼지려면 시간이 걸립니다. 기다리는 동안 4장부터 진행하고 8장 진행하기 전에 확인해주세요.
확인은 집 PC에서 합니다. 응답이 로드밸런서이면 됩니다.

```powershell
nslookup user.darkhanmarie.site 8.8.8.8
```

## 4. S3

직원 사진과 결재 첨부는 버킷 하나를 같이 씁니다. 객체 키는 서버가 만듭니다.

| 용도 | 키 |
|---|---|
| 직원 사진 | `{테넌트 UUID}/profile/{UUID}.{확장자}` |
| 결재 첨부 | `{테넌트 UUID}/approvals/{문서 ID}/{UUID}{확장자}` |

S3 콘솔에서 버킷을 만듭니다. 버킷 네임스페이스는 `계정 리전 네임스페이스(권장)`입니다. 리전은 서울 `ap-northeast-2`입니다. 이름 접두사는 `groupware`입니다. 콘솔이 `269498260397`와 `ap-northeast-2`, `-an`을 붙여 버킷 이름은 `groupware-269498260397-ap-northeast-2-an`이 됩니다. 퍼블릭 액세스는 모두 차단합니다. 나머지는 기본으로 생성합니다.

이 전체 이름을 `groupware-app.yaml`의 `S3_BUCKET`에 넣습니다.

IAM 사용자 이름은 `groupware-s3`입니다. 권한 정책 이름도 `groupware-s3`입니다.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["s3:ListBucket"],
      "Resource": "arn:aws:s3:::groupware-269498260397-ap-northeast-2-an"
    },
    {
      "Effect": "Allow",
      "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::groupware-269498260397-ap-northeast-2-an/*"
    }
  ]
}
```

이 사용자의 보안 자격 증명에서 액세스 키 만들기를 누릅니다. 화면은 액세스 키 모범 사례 및 대안입니다. 사용 사례는 `AWS 컴퓨팅 서비스에서 실행되는 애플리케이션`입니다. hr-service와 approval-service가 EKS에서 이 키를 읽습니다. 확인란을 켜고 다음을 누릅니다. 설명 태그는 비웁니다. 비밀 액세스 키는 이 화면에서만 보입니다.

`groupware-app.yaml`에 넣습니다. AWS S3이면 `S3_ENDPOINT`는 비웁니다.

| 키 | 값 |
|---|---|
| `S3_BUCKET` | `groupware-269498260397-ap-northeast-2-an` |
| `S3_REGION` | `ap-northeast-2` |
| `S3_ENDPOINT` | 빈 문자열 |
| `S3_ACCESS_KEY` | 사용자 `groupware-s3`의 액세스 키 |
| `S3_SECRET_KEY` | 사용자 `groupware-s3`의 시크릿 키 |

이 값은 6장에서 Secret을 적용할 때 올라갑니다. 이미 파드가 떠 있으면 Secret을 다시 적용하고 `hr-service`와 `approval-service` 파드를 지웁니다. `S3_BUCKET`이 비어 있으면 hr-service는 사진을 파드 디스크에 저장합니다. 파드를 다시 만들면 그 파일은 사라집니다.

## 5. RDS

배포 데이터베이스는 RDS PostgreSQL 17 인스턴스 하나입니다. 그 안에 데이터베이스 6개를 둡니다. 스키마 Job이 데이터베이스와 테이블, `ai_service`의 `vector` 확장을 만듭니다. 콘솔에서 데이터베이스 6개를 미리 만들 필요는 없습니다.

| 데이터베이스 |
|---|
| `user_service` |
| `hr_service` |
| `attendance_service` |
| `payroll_service` |
| `approval_service` |
| `ai_service` |

#### 5-1. 데이터베이스 만들기
RDS 콘솔에서 데이터베이스를 만듭니다.

`데이터베이스 생성` 버튼에서 `전체 구성`을 선택합니다.
- 템플릿은 개발/테스트로 시작해도 됩니다.
- 가용성 및 내구성: 단일 AZ DB 인스턴스 배포(인스턴스 1개)
- 엔진은 PostgreSQL 17.12-R1입니다.
- 마스터 사용자 이름은 `groupware-infra.yaml`의 `postgres-user`와 같게 둡니다. 배포 가이드의 기본값은 `postgres`입니다.
- 마스터 암호는 `postgres-password`와 같게 둡니다.
- 기본 설정은 자동 백업이 활성화됩니다.

- `인스턴스 구성`에서 서비스 6개가 커넥션 풀을 열므로 `인스턴스 유형`은 `db.t3.small` 이상으로 잡습니다.

- `스토리지`는 `gp3`입니다. `할당된 스토리지`는 `20GiB` 입니다.
`추가 스토리지 구성`에서 `스토리지 자동 조정`은 끕니다.
- `연결`의 `VPC`는 1장 노드와 같은 VPC입니다. `퍼블릭 액세스`는 끕니다.
- `기존 VPC 보안 그룹`은 `default` 로 두지만 나중에 보안 그룹 인바운드에 사용자 지정 TCP 5432을 추가합니다.

인스턴스가 Available이 되면 엔드포인트 호스트 이름을 복사합니다. 포트는 5432입니다.

#### 5-2. groupware-infra.yaml 바꾸기
`groupware-infra.yaml`을 바꿉니다.

```yaml
postgres-host: "엔드포인트호스트"
postgres-user: "postgres"
postgres-password: "마스터암호"
postgres-sslmode: "require"
```

이 파일은 6장에서 Secret으로 적용합니다. 7장 뒤의 Sync의 Job `groupware-schema`가 RDS에 데이터베이스와 테이블을 만듭니다. 클러스터 안에는 Postgres를 만들지 않습니다.

`vector` 생성이 권한 오류로 실패하면, 파라미터 그룹의 `shared_preload_libraries`에 `vector`를 넣고 RDS를 재시작한 뒤 Sync합니다.

로컬 `compose.yaml` 데이터는 RDS로 복사되지 않습니다. 배포 데이터베이스는 스키마 Job이 빈 상태로 만듭니다.

#### 5-3. 보안 그룹 수정하기
RDS 콘솔에서 방금 만든 데이터베이스를 엽니다. `연결 및 보안` 탭의 `VPC 보안 그룹`에서 `default`를 누릅니다.
보안 그룹 화면의 해당 보안 그룹 ID를 누르고 `인바운드 규칙`에서 `인바운드 규칙 편집`을 누릅니다.

`규칙 추가`를 누릅니다. 유형은 `PostgreSQL`이고 프로토콜은 `TCP`, 포트는 `5432`입니다. 소스는 EKS 콘솔에서 클러스터 `groupware`를 연 뒤 `네트워킹` 탭에 있는 클러스터 보안 그룹입니다. `규칙 저장`을 누릅니다.

## 6. 클러스터에 프로젝트 올리기

이 절은 EKS에 프로젝트를 올리고, Argo CD로 Sync할 수 있게 합니다. 공개 주소로 사이트가 열리려면 Ingress와 파드가 이 클러스터에 있어야 합니다.

이 절의 명령은 집 PC PowerShell에서 칩니다. `kubectl`은 2장에서 맞춘 EKS kubeconfig를 봅니다.

Secret 파일은 집 PC에서 만듭니다. `groupware-infra.yaml`과 `groupware-app.yaml`의 값은 `docs/배포-가이드.md` 1장대로 채웁니다.

`groupware-infra.yaml`과 `groupware-app.yaml`은 `.gitignore`에 있습니다. `git status`에 나오면 안 됩니다.

Argo CD가 없으면 Application을 등록할 수 없습니다. 아래 명령은 이 클러스터에 Argo CD를 설치하는 작업입니다.

```powershell
kubectl create namespace argocd
kubectl apply -n argocd -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml
kubectl wait --namespace argocd --for=condition=Ready pod --all --timeout=300s
```

스키마 SQL은 `k8s/base` 밖에 있습니다. Argo CD 3는 Application 매니페스트의 `kustomize.buildOptions`를 받지 않습니다. 아래 명령은 ConfigMap `argocd-cm`에 그 옵션을 넣는 작업입니다.

```powershell
'{"data":{"kustomize.buildOptions":"--load-restrictor LoadRestrictionsNone"}}' | Set-Content -Encoding ascii $env:TEMP\argocd-cm.json
kubectl -n argocd patch cm argocd-cm --type merge --patch-file $env:TEMP\argocd-cm.json
kubectl -n argocd rollout restart deploy/argocd-repo-server
kubectl -n argocd rollout status deploy/argocd-repo-server
```

Application `groupware-platform`은 `https://github.com/ibm05-team-3/groupware-platform.git`의 `main` 브랜치에서 `k8s/overlays/aws`를 읽습니다. 저장소는 공개입니다. Argo CD는 로그인 없이 `main`을 읽습니다. 이 overlay는 클러스터 안 Postgres를 만들지 않습니다. 자동 Sync는 없습니다.

프로젝트와 Application을 등록합니다. Application 매니페스트에는 `kustomize.buildOptions`를 넣지 않습니다.

```powershell
kubectl apply -f k8s\argocd\project.yaml
kubectl apply -f k8s\argocd\application.yaml
```

Secret `groupware-infra`와 `groupware-app`은 Git에 없습니다. Sync는 이 Secret을 만들지 않습니다. 아래 명령은 네임스페이스 `groupware`를 만들고 두 Secret을 적용하는 작업입니다. Secret 매니페스트의 네임스페이스는 `groupware`입니다. `postgres-host`는 5장에서 넣은 RDS 엔드포인트입니다.

```powershell
kubectl create namespace groupware --dry-run=client -o yaml | kubectl apply -f -
kubectl apply -f k8s\base\platform\groupware-infra.yaml
kubectl apply -f k8s\base\platform\groupware-app.yaml
```

값을 바꾼 뒤에는 같은 명령을 다시 실행합니다. 그 다음 해당 값을 읽는 파드를 재시작합니다. 이미 떠 있는 프로세스는 Secret 변경을 다시 읽지 않습니다.

이미지가 ECR에 없거나 노드 역할에 `AmazonEC2ContainerRegistryReadOnly`가 없으면 파드는 `ImagePullBackOff`가 됩니다. 이미지 올리기는 7장입니다.

config-server는 기동할 때 [groupware-platform-config](https://github.com/ibm05-team-3/groupware-platform-config)의 `main`을 clone합니다. 그 브랜치를 클러스터에서 읽을 수 있어야 합니다. 비공개이면 config-server가 설정을 받지 못하고, `fail-fast`인 서비스는 뜨지 않습니다.

Sync 명령은 7장 뒤에 있습니다.

Argo CD 웹 화면은 공개 주소가 없습니다. 집 PC에서 아래 명령을 실행하고 그 창은 켜 둡니다. 다른 명령은 새 PowerShell에서 칩니다.

```powershell
kubectl port-forward svc/argocd-server -n argocd 8080:443
```

브라우저에서 `https://localhost:8080`을 엽니다. 인증서 경고가 나와도 이 주소가 Argo CD입니다. 사용자는 `admin`입니다. 비밀번호는 아래 명령이 출력합니다.

```powershell
kubectl -n argocd get secret argocd-initial-admin-secret -o go-template="{{.data.password | base64decode}}"
```

## 7. ECR

#### 7-1. ECR에 프라이빗 리포지토리 만들기
ECR에 프라이빗 리포지토리 11개를 만듭니다. 이름은 서비스 이름과 같습니다.

`eureka-server`, `config-server`, `api-gateway`, `user-service`, `hr-service`, `attendance-service`, `payroll-service`, `approval-service`, `ai-service`, `tenant-web`, `platform-web`

```powershell
$names = @(
  "eureka-server", "config-server", "api-gateway", "user-service", "hr-service",
  "attendance-service", "payroll-service", "approval-service", "ai-service",
  "tenant-web", "platform-web"
)
foreach ($name in $names) {
  aws ecr create-repository --region ap-northeast-2 --repository-name $name
}
```

이미 있는 이름은 `RepositoryAlreadyExistsException`이 나고, 나머지 이름은 계속 만들어집니다.

#### 7-2. 이미지 올리는 IAM 사용자 만들기
이미지를 올리는 IAM 사용자는 `groupware-ecr-push`입니다. 집 PC `aws configure`의 키와 S3 키는 GitHub에 넣지 않습니다.

권한 정책 이름은 `groupware-ecr-push`입니다. `계정ID`는 `aws sts get-caller-identity`의 `Account`입니다. `ecr:GetAuthorizationToken`은 리소스가 `*`입니다.

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["ecr:GetAuthorizationToken"],
      "Resource": "*"
    },
    {
      "Effect": "Allow",
      "Action": [
        "ecr:BatchCheckLayerAvailability",
        "ecr:InitiateLayerUpload",
        "ecr:UploadLayerPart",
        "ecr:CompleteLayerUpload",
        "ecr:PutImage",
        "ecr:BatchGetImage"
      ],
      "Resource": "arn:aws:ecr:ap-northeast-2:<계정ID>:repository/*"
    }
  ]
}
```

이 사용자의 보안 자격 증명에서 액세스 키 만들기를 누릅니다. 화면은 액세스 키 모범 사례 및 대안입니다. 사용 사례는 `써드 파티 서비스`입니다. GitHub Actions가 이 키로 이미지를 ECR에 올립니다. 확인란을 켜고 다음을 누릅니다. 설명 태그는 비웁니다. 비밀 액세스 키는 이 화면에서만 보입니다.

만든 액세스 키를 GitHub 저장소 Settings → Secrets and variables → Actions에서 Repository secrets에 넣습니다. Git 저장소에 올리지 않습니다.

| Secret | 값 |
|---|---|
| `AWS_ACCESS_KEY_ID` | 액세스 키 ID |
| `AWS_SECRET_ACCESS_KEY` | 비밀 액세스 키 |

#### 7-3. 이미지를 만들어 ECR에 올리는 GitHub Actions 워크플로 만들기
이미지를 만들어 ECR에 올리는 워크플로는 `.github/workflows/images.yaml`입니다. 이 파일이 `main`에 있으면 `services/**` 또는 `frontends/**` 변경을 GitHub Actions가 빌드하고 push합니다. 화면 이미지의 `VITE_` 값은 빌드할 때 박힙니다. 도메인을 바꾸면 그 워크플로의 `build_args`와 이 문서 앞의 파일 목록을 함께 바꿉니다. `matrix`와 `build_args`는 그대로 둡니다. `permissions`는 `contents: read`입니다.

`.github/workflows/images.yaml`의 `aws-region`은 지금 `us-east-1`입니다. `ap-northeast-2`로 바꿉니다. 로그인과 태그는 아래입니다. 태그의 레지스트리는 로그인 결과라서 계정 ID를 워크플로 파일에 적지 않습니다.

```yaml
      - uses: aws-actions/configure-aws-credentials@v4
        with:
          aws-access-key-id: ${{ secrets.AWS_ACCESS_KEY_ID }}
          aws-secret-access-key: ${{ secrets.AWS_SECRET_ACCESS_KEY }}
          aws-region: ap-northeast-2
      - id: login-ecr
        uses: aws-actions/amazon-ecr-login@v2
      - uses: docker/build-push-action@v6
        with:
          context: ${{ matrix.context }}
          push: true
          tags: ${{ steps.login-ecr.outputs.registry }}/${{ matrix.name }}:latest
          build-args: ${{ matrix.build_args }}
```

앱 Deployment의 `image`는 지금 `269498260397.dkr.ecr.us-east-1.amazonaws.com/<서비스>:latest`입니다. 이것을 `<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com/<서비스>:latest`로 바꿉니다. 리전은 서울입니다.

저장소 전체에서 `269498260397.dkr.ecr.us-east-1.amazonaws.com`을 `<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com`으로 한 번에 바꿉니다. 대상은 `k8s/base/platform` 앱 Deployment의 `image`, `k8s/base/kustomization.yaml`의 `images.name`, 이 문서의 이미지 주소입니다.

```powershell
$from = "269498260397.dkr.ecr.us-east-1.amazonaws.com"
$to = "269498260397.dkr.ecr.ap-northeast-2.amazonaws.com"
Get-ChildItem -Recurse -File -Include *.yaml,*.yml,*.md |
  Where-Object { $_.FullName -notmatch '\\.git\\' } |
  ForEach-Object {
    $text = [IO.File]::ReadAllText($_.FullName)
    if ($text.Contains($from)) {
      $text = $text.Replace($from, $to)
      [IO.File]::WriteAllText($_.FullName, $text)
    }
  }
```

`<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com`으로 바꾼 `k8s/base/platform`과 `k8s/base/kustomization.yaml`, 그리고 `aws-region`을 `ap-northeast-2`로 바꾼 `.github/workflows/images.yaml`을 `main`에 푸시합니다. 이 푸시로 이미지 11개가 ECR에 올라갑니다. 앱 Deployment의 `image`와 `images.name`은 `<계정ID>.dkr.ecr.ap-northeast-2.amazonaws.com/<서비스>:latest`입니다. Sync는 `main`에 있는 그 `image`를 클러스터에 넣습니다.

#### 7-4. ArgoCD에 Sync를 요청하기
노드는 1장 역할 `groupware-eks-node`의 `AmazonEC2ContainerRegistryReadOnly`로 ECR에서 이미지를 받습니다.

Actions가 성공하면 서울 리전 ECR 리포지토리에 `latest`가 있습니다.

```powershell
aws ecr describe-images --region ap-northeast-2 --repository-name user-service
```

`imagePullPolicy`가 `Always`이므로 이미 떠 있는 파드는 새 `latest`를 스스로 받지 않습니다. CI가 끝난 뒤 해당 파드를 지웁니다.

```powershell
kubectl delete pod -n groupware -l app.kubernetes.io/name=user-service
```

아래 명령은 Application `groupware-platform`에 Sync를 요청하는 작업입니다. 자동 Sync는 없으므로 이 명령을 실행합니다. 패치는 `operation.sync`만 넣고, Argo CD는 그 필드를 Sync 한 번으로 처리합니다. 5장에서 `postgres-host`를 채우고, 6장에서 Secret을 적용하고, 7장에서 이미지를 ECR에 올린 뒤에 합니다. 7장에서 바꾼 레지스트리 주소는 `main`에 있어야 합니다.

```powershell
'{"operation":{"sync":{}}}' | Set-Content -Encoding ascii $env:TEMP\groupware-sync.json
kubectl patch application groupware-platform -n argocd --type merge --patch-file $env:TEMP\groupware-sync.json
```

Sync 중 Job `groupware-schema`가 서비스 데이터베이스와 테이블을 만듭니다. 테이블이 이미 있으면 생성 SQL은 다시 실행하지 않습니다.

Sync가 끝나면 Ingress `groupware`, Ingress `groupware-tenant-web`, 앱 파드가 생깁니다. 스키마 Job이 실패하면 서비스 파드는 테이블이 없어 준비 상태가 되지 않습니다.

다음과 같은 문제가 있으면 파드는 `ImagePullBackOff`가 됩니다.
- ECR에 해당 이미지가 업로드되지 않은 경우
- 이미지 이름이나 태그가 계정 ID, 리전, 서비스 이름과 다른 경우
- 노드 역할에 `AmazonEC2ContainerRegistryReadOnly`가 없는 경우

```powershell
kubectl get pods -n groupware
kubectl logs -n groupware job/groupware-schema
```

#### 7-5. 첫 본사 관리자를 RDS에 넣기
7장 뒤의 Sync로 `user_service`와 `users`, `roles`, `user_platform_roles`가 생긴 뒤 첫 본사 관리자를 이 RDS에 넣습니다.

운영 프로파일은 관리자 계정을 만들지 않습니다. 개발 프로파일의 `InitialDataLoader`만 `admin@naver.com`과 본사 역할 `platform_admin`을 넣습니다. 배포의 `SPRING_PROFILES_ACTIVE`는 `prod`입니다.

첫 관리자 한 명은 `user_service` 데이터베이스에 직접 넣습니다. 7장 뒤의 Sync로 `users`, `roles`, `user_platform_roles`가 생긴 뒤에 합니다. 같은 이메일이 이미 있으면 다시 넣지 않습니다. `platform_admin` 행은 스키마 Job의 `roles-invitation.sql`이 만듭니다. 그 행이 없으면 역할 INSERT가 실패합니다.

비밀번호는 평문으로 넣지 않습니다. `users.password`는 `{bcrypt}`로 시작하는 해시입니다. 이 SQL과 평문 비밀번호는 Git에 올리지 않습니다.

해시를 만듭니다. `admin:` 뒤를 복사하고 앞에 `{bcrypt}`를 붙입니다. `$2y$`는 그대로 둡니다.

```powershell
docker run --rm httpd:2.4-alpine htpasswd -nbB admin '여기에-비밀번호'
```

이메일은 소문자로 넣습니다. 이 RDS의 `user_service`에 접속합니다. `엔드포인트호스트`는 5장에서 복사한 RDS 엔드포인트입니다.

```powershell
kubectl run psql --rm -it --restart=Never -n groupware --image=postgres:17.11-alpine -- psql "host=엔드포인트호스트 port=5432 dbname=user_service user=postgres sslmode=require"
```

`If you don't see a command prompt, try pressing enter.`가 나오면 `groupware-infra.yaml`의 `postgres-password`를 입력하고 Enter를 누릅니다. 입력한 글자는 화면에 보이지 않습니다. `user_service=>`가 보이면 아래 SQL을 실행합니다.

`<이메일>`과 `<해시>`만 바꾼 뒤 실행합니다. `<해시>`에는 `{bcrypt}$2y$...` 전체를 넣습니다.

```sql
INSERT INTO users (email, password, enabled, account_non_locked, created_at, updated_at)
VALUES ('<이메일>', '<해시>', TRUE, TRUE, NOW(), NOW())
RETURNING id;

INSERT INTO user_platform_roles (user_id, role, scope, created_at, updated_at)
VALUES ('<방금 나온 id>', 'platform_admin', 'PLATFORM', NOW(), NOW());
```

이 계정으로 `https://admin.darkhanmarie.site` 본사 화면에 로그인합니다. 고객사 화면은 `https://user.darkhanmarie.site`이고, 고객사 주소는 `https://<slug>.user.darkhanmarie.site`입니다.

## 8. 인증서

이 장은 `user`, `admin`, `api`, `eureka`, `grafana`, `prometheus`, `rabbitmq` 인증서를 발급합니다. 결과는 Secret `groupware-tls`입니다. 고객사 주소 `*.user.darkhanmarie.site`은 아래에서 인증서 한 장으로 발급합니다.

이 장을 진행하기 전에 집 PC에서 아래 조회가 2장 로드밸런서를 가리켜야 합니다. 다른 주소이거나 이름이 없으면 이름 조회가 아직 퍼지지 않은 것입니다.

```powershell
nslookup user.darkhanmarie.site 8.8.8.8
```

cert-manager가 이 클러스터에서 인증서를 발급합니다. `k8s/base/platform/ingress.yaml`에는 `cert-manager.io/cluster-issuer: letsencrypt-prod`와 Secret `groupware-tls`가 이미 있습니다. 그 파일에 같은 값을 다시 넣지 않습니다.

발급 전에 7장 뒤의 Sync와 3장 DNS가 끝나 있어야 합니다. Let’s Encrypt는 `http://호스트/.well-known/acme-challenge/`로 2장 로드밸런서의 80번에 접속합니다.

#### 8-1. cert-manager 저장소 매니페스트에 설치하기
cert-manager는 저장소 매니페스트에 없습니다. 아래 명령은 이 클러스터에 한 번 설치하는 작업입니다. 집 PC PowerShell에서 칩니다.

```powershell
kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.21.3/cert-manager.yaml
kubectl wait --namespace cert-manager --for=condition=Ready pod --all --timeout=180s
```

#### 8-2. 고정 주소 인증서 발급하기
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

아래 명령은 ClusterIssuer를 이 클러스터에 적용하는 작업입니다. 집 PC PowerShell에서 칩니다.

```powershell
kubectl apply -f keystore\secret\letsencrypt-prod.yaml
kubectl get certificate -n groupware
kubectl describe certificate groupware-tls -n groupware
```

ClusterIssuer가 생기면 cert-manager가 7장 뒤의 Sync로 올라간 Ingress `groupware`를 보고 `Certificate` `groupware-tls`를 만듭니다. `READY`가 `True`이면 `https://user.darkhanmarie.site`, `https://admin.darkhanmarie.site`, `https://api.darkhanmarie.site`이 열립니다. `wrong status code '404'`이면 챌린지 Ingress가 이 EKS 클러스터가 아닌 다른 클러스터에 있습니다. 2장의 kubeconfig가 `groupware`를 보는지 확인합니다.

#### 8-3. *.user.darkhanmarie.site 인증서 발급하기
`*.user.darkhanmarie.site` 인증서 한 장을 발급해 Secret `groupware-tenant-web-tls`에 넣습니다. `https://<slug>.user.darkhanmarie.site`은 이 인증서를 같이 씁니다. 고객사를 만들 때마다 다시 받지 않습니다.

3장의 `*.user` 별칭이 로드밸런서를 가리키고 있어야 합니다. 아래 명령을 치면 certbot이 TXT 값을 출력하고 Enter를 기다립니다. Enter는 누르지 않습니다. AWS 콘솔에서 Route 53으로 들어가 3장의 호스팅 영역 `darkhanmarie.site`를 엽니다. 레코드를 생성합니다. 레코드 유형은 TXT입니다. 레코드 이름은 `_acme-challenge.user`이고, 값은 방금 출력된 문자열입니다. 따옴표는 붙이지 않습니다. 가비아 DNS에는 이 레코드를 만들지 않습니다.

아래 명령은 집 PC에서 Docker로 certbot을 실행합니다. `you@example.com`은 이 장 ClusterIssuer의 `email`과 같은 주소로 바꿉니다. 인증서 파일은 `keystore/secret/letsencrypt`에 쌓입니다. 이 폴더는 Git에 올리지 않습니다.

```powershell
docker run --rm -it -v "${PWD}/keystore/secret/letsencrypt:/etc/letsencrypt" certbot/certbot certonly --manual --preferred-challenges dns --agree-tos --email you@example.com -d "*.user.darkhanmarie.site"
```

저장한 뒤 집 PC에서 확인합니다.

```powershell
nslookup -type=TXT _acme-challenge.user.darkhanmarie.site 8.8.8.8
```

응답에 certbot이 출력한 문자열이 보이면 certbot 창에서 Enter를 누릅니다. 그 전에 누르면 발급이 실패합니다. 구매한 도메인이 다르면 `-d`와 아래 경로의 `user.darkhanmarie.site`도 그 이름으로 바꿉니다. `live`의 pem은 Windows에서 열리지 않는 연결이라 `archive`의 실제 파일을 씁니다. 갱신하면 파일 이름 번호가 올라갑니다.

```powershell
kubectl create secret tls groupware-tenant-web-tls -n groupware --cert=keystore/secret/letsencrypt/archive/user.darkhanmarie.site/fullchain1.pem --key=keystore/secret/letsencrypt/archive/user.darkhanmarie.site/privkey1.pem --dry-run=client -o yaml | kubectl apply -f -
```

이 Secret은 Git에 올리지 않습니다. Ingress `groupware-tenant-web`이 이 Secret을 읽습니다. 발급이 끝나면 Route 53의 TXT 레코드는 지웁니다.

브라우저에서 `https://acme.user.darkhanmarie.site`을 엽니다. 자물쇠가 보이면 인증서가 적용된 것입니다. 이 주소는 tenant-web으로 들어갑니다. 실제 고객사 주소는 `https://<slug>.user.darkhanmarie.site`입니다.

인증서 유효 기간은 90일입니다. cert-manager는 이 Secret을 갱신하지 않습니다. 만료 전에 같은 certbot 명령을 다시 실행하고, TXT 레코드는 새로 출력된 값으로 다시 만듭니다. 발급이 끝나면 위의 Secret 명령을 다시 실행합니다.

## 9. 배포 확인

아래 주소는 `darkhanmarie.site`입니다. 실제 이름은 `k8s/base/platform/ingress.yaml`과 `ingress-tenant-web.yaml`의 `host`와 같습니다.

아래 명령어는 `nslookup`으로 도메인 이름이 어떤 주소로 응답하는지 조회하는 작업입니다.

```powershell
nslookup user.darkhanmarie.site
nslookup admin.darkhanmarie.site
nslookup api.darkhanmarie.site
```

응답이 2장의 로드밸런서이면 브라우저에서 `https://user.darkhanmarie.site`, `https://admin.darkhanmarie.site`, `https://api.darkhanmarie.site`을 엽니다. 7장 뒤의 Sync로 이 클러스터에 Ingress와 파드가 올라가 있어야 페이지가 나옵니다.

고객사 주소는 `https://<slug>.user.darkhanmarie.site`입니다. `<slug>`는 테넌트의 slug입니다. 고정 주소 인증서를 끝내면 `user`, `admin`, `api`의 HTTPS가 열리고, 고객사 인증서를 끝내면 고객사 주소의 HTTPS가 열립니다.

구매한 도메인으로 맞출 파일은 문서 앞의 목록과 같습니다. 이름을 바꾼 뒤 이미지를 다시 빌드하고 Sync합니다.

