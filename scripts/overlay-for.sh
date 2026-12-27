# Sourced by bump-config.sh and changed-services.sh: where the config repo deploys each service.
overlay_for() {
  case "$1" in
    api)              echo "apps/api/overlays/cloudpe/api" ;;
    resource-monitor) echo "apps/api/overlays/cloudpe/resource-monitor" ;;
    mcp)              echo "apps/mcp/overlays/cloudpe" ;;
    frontend)         echo "apps/frontend/overlays/cloudpe" ;;
    warehouse)        echo "apps/warehouse/overlays/cloudpe" ;;
    warehouse-ui)     echo "apps/warehouse-ui/overlays/cloudpe" ;;
    finance)          echo "apps/finance/overlays/cloudpe" ;;
    finance-ui)       echo "apps/finance-ui/overlays/cloudpe" ;;
    *) echo "unknown service: $1" >&2; return 1 ;;
  esac
}
