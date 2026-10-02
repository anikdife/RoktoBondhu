package api

import (
    "crypto/rand"
    "encoding/hex"
    "errors"
    "io"
    "net/http"
    "os"
    "path/filepath"
    "strings"
)

const maxRequestDocumentBytes = 10 << 20

func (s *Server) handleUploadRequestDocument(w http.ResponseWriter, r *http.Request) {
    identity := getIdentity(r)
    r.Body = http.MaxBytesReader(w, r.Body, maxRequestDocumentBytes+(1<<20))
    if err := r.ParseMultipartForm(maxRequestDocumentBytes); err != nil {
        respondError(w, http.StatusBadRequest, "document must be a PDF, JPEG, or PNG no larger than 10 MB")
        return
    }
    file, _, err := r.FormFile("document")
    if err != nil {
        respondError(w, http.StatusBadRequest, "multipart field 'document' is required")
        return
    }
    defer file.Close()

    header := make([]byte, 512)
    n, err := io.ReadFull(file, header)
    if err != nil && err != io.ErrUnexpectedEOF {
        respondError(w, http.StatusBadRequest, "could not read document")
        return
    }
    header = header[:n]
    mime := http.DetectContentType(header)
    ext := map[string]string{"application/pdf": ".pdf", "image/jpeg": ".jpg", "image/png": ".png"}[mime]
    if ext == "" {
        respondError(w, http.StatusUnsupportedMediaType, "only PDF, JPEG, and PNG documents are accepted")
        return
    }

    random := make([]byte, 16)
    if _, err := rand.Read(random); err != nil {
        respondError(w, http.StatusInternalServerError, "creating secure document name")
        return
    }
    fileName := hex.EncodeToString(random) + ext
    relativePath := filepath.Join(identity.Donor.ID, fileName)
    absoluteDir := filepath.Join(s.cfg.RequestDocumentDir, identity.Donor.ID)
    if err := os.MkdirAll(absoluteDir, 0700); err != nil {
        respondError(w, http.StatusInternalServerError, "preparing document storage")
        return
    }
    destination, err := os.OpenFile(filepath.Join(absoluteDir, fileName), os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0600)
    if err != nil {
        respondError(w, http.StatusInternalServerError, "saving document")
        return
    }
    defer destination.Close()
    if _, err := destination.Write(header); err != nil {
        respondError(w, http.StatusInternalServerError, "saving document")
        return
    }
    written, err := io.Copy(destination, io.LimitReader(file, maxRequestDocumentBytes-int64(len(header))+1))
    if err != nil || written > maxRequestDocumentBytes-int64(len(header)) {
        _ = os.Remove(filepath.Join(absoluteDir, fileName))
        respondError(w, http.StatusRequestEntityTooLarge, "document exceeds 10 MB")
        return
    }
    respondJSON(w, http.StatusCreated, map[string]string{
        "document_ref": filepath.ToSlash(relativePath),
        "content_type": mime,
    })
}

func (s *Server) removeRequestDocument(documentRef string) error {
    if documentRef == "" {
        return nil
    }
    storageRoot, err := filepath.Abs(s.cfg.RequestDocumentDir)
    if err != nil {
        return err
    }
    documentPath, err := filepath.Abs(filepath.Join(storageRoot, filepath.FromSlash(documentRef)))
    if err != nil {
        return err
    }
    relative, err := filepath.Rel(storageRoot, documentPath)
    if err != nil || relative == ".." || strings.HasPrefix(relative, ".."+string(os.PathSeparator)) {
        return errors.New("document reference escapes storage root")
    }
    if err := os.Remove(documentPath); err != nil && !os.IsNotExist(err) {
        return err
    }
    parent := filepath.Dir(documentPath)
    if parent != storageRoot {
        _ = os.Remove(parent)
    }
    return nil
}
func (s *Server) handleGetRequestDocument(w http.ResponseWriter, r *http.Request) {
    identity := getIdentity(r)
    req, err := s.store.GetRequestByID(r.Context(), r.PathValue("id"))
    if err != nil {
        respondError(w, http.StatusNotFound, "request not found")
        return
    }

    allowed := (req.CreatorUserID != nil && *req.CreatorUserID == identity.Donor.ID) ||
        (req.MatchedDonorID != nil && *req.MatchedDonorID == identity.Donor.ID)
    if !allowed {
        // Use the same live coordinates as the feed that exposed the file
        // icon. The stored profile location can be older than the current
        // device position, which previously made a visible proof fail here.
        lat, lng := identity.Donor.Lat, identity.Donor.Lng
        if liveLat, liveLng, ok := parseLatLngQuery(r); ok {
            lat, lng = liveLat, liveLng
        }
        visible, listErr := s.store.ListNearbyRequestsForDonor(
            r.Context(), identity.Donor.ID, identity.Donor.PhoneNumber,
            lat, lng, s.cfg.RequestRadiusKM, identity.Donor.BloodGroup,
        )
        if listErr != nil {
            respondError(w, http.StatusInternalServerError, "checking document access")
            return
        }
        for i := range visible {
            if visible[i].ID == req.ID {
                allowed = true
                break
            }
        }
    }
    if !allowed {
        respondError(w, http.StatusForbidden, "this request is not available to this donor")
        return
    }
    if req.RequisitionProofURL == nil || *req.RequisitionProofURL == "" {
        respondError(w, http.StatusNotFound, "this request has no hospital document")
        return
    }

    storageRoot, err := filepath.Abs(s.cfg.RequestDocumentDir)
    if err != nil {
        respondError(w, http.StatusInternalServerError, "resolving document storage")
        return
    }
    documentPath, err := filepath.Abs(filepath.Join(storageRoot, filepath.FromSlash(*req.RequisitionProofURL)))
    if err != nil {
        respondError(w, http.StatusNotFound, "document not found")
        return
    }
    relative, err := filepath.Rel(storageRoot, documentPath)
    if err != nil || relative == ".." || strings.HasPrefix(relative, ".."+string(os.PathSeparator)) {
        respondError(w, http.StatusForbidden, "invalid document reference")
        return
    }
    file, err := os.Open(documentPath)
    if err != nil {
        respondError(w, http.StatusNotFound, "document not found")
        return
    }
    defer file.Close()
    stat, err := file.Stat()
    if err != nil {
        respondError(w, http.StatusInternalServerError, "reading document")
        return
    }
    mime := "application/octet-stream"
    switch strings.ToLower(filepath.Ext(documentPath)) {
    case ".pdf":
        mime = "application/pdf"
    case ".jpg", ".jpeg":
        mime = "image/jpeg"
    case ".png":
        mime = "image/png"
    }
    w.Header().Set("Content-Type", mime)
    w.Header().Set("Content-Disposition", "inline")
    w.Header().Set("X-Content-Type-Options", "nosniff")
    http.ServeContent(w, r, filepath.Base(documentPath), stat.ModTime(), file)
}